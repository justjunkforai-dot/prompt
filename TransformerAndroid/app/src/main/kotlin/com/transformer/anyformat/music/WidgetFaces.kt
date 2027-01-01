package com.transformer.anyformat.music

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.transformer.anyformat.R
import com.transformer.anyformat.ui.MainActivity
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Draws the widgets. Black glass that takes on a little of the cover's colour, like the app. Not on the main thread. */
class WidgetFaces(private val context: Context) {
    /** What the song's widget lies in. Another one of them lets the new song slide in, see [Widgets]. */
    internal var entrance = R.layout.widget_room
    private val density = context.resources.displayMetrics.density
    /** Letters grow with the phone's setting, but only as far as the widgets have room. */
    private val letters = context.resources.configuration.fontScale.coerceIn(0.9f, 1.2f)
    private val covers = HashMap<Pair<Bitmap, Int>, Bitmap>()

    // MARK: Pieces

    private fun views(layout: Int) = RemoteViews(context.packageName, layout)
    /** The glass, with a face on it. A tap anywhere else opens the app at [door]. */
    private fun room(size: SizeF, tint: Int?, door: String, face: RemoteViews, layout: Int = R.layout.widget_room) = views(layout).apply {
        setImageViewBitmap(R.id.tint, glow(size, tint))
        removeAllViews(R.id.content)
        addView(R.id.content, face)
        setOnClickPendingIntent(android.R.id.background, door(door))
    }
    private fun RemoteViews.words(id: Int, text: String, size: Float) { setTextViewText(id, text); setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, size * letters) }
    private fun RemoteViews.show(id: Int, on: Boolean) = setViewVisibility(id, if (on) View.VISIBLE else View.GONE)
    private fun RemoteViews.button(id: Int, word: String, name: String) { setOnClickPendingIntent(id, press(word)); setContentDescription(id, name) }

    private fun press(word: String): PendingIntent =
        PendingIntent.getBroadcast(context, 0, Intent(context, Press::class.java).setAction("press").setData(Uri.fromParts("press", word, null)).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun door(way: String): PendingIntent =
        PendingIntent.getActivity(context, 0, Intent(Intent.ACTION_VIEW, Uri.parse("transformer:$way"), context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Two soft lights in the cover's colour. Drawn small, because it has no edges. */
    private fun glow(size: SizeF, tint: Int?): Bitmap {
        // Older phones don't cut the corners of widgets.
        val isCut = Build.VERSION.SDK_INT >= 31
        val scale = if (isCut) 0.5f else min(density, 1.5f)
        val w = max(1, (size.width * scale).roundToInt()); val h = max(1, (size.height * scale).roundToInt())
        val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        fun light(x: Float, y: Float, reach: Float, color: Int, strength: Float) {
            paint.shader = RadialGradient(x * w, y * h, max(1f, reach * scale), (color and 0xFFFFFF) or ((strength * 255).toInt() shl 24), color and 0xFFFFFF, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        }
        if (tint == null) light(0.12f, 0.02f, 220f, 0xFFFFFF, 0.12f) else {
            light(0.1f, 0f, 300f, tint, 0.85f)
            light(1f, 1f, 240f, tint, 0.45f)
            paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0x14000000, 0x6B000000, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        }
        return if (isCut) image else rounded(image, context.resources.getDimension(R.dimen.widget_radius) / w)
    }
    /** [radius] is a part of the width. */
    private fun rounded(image: Bitmap, radius: Float): Bitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888).also {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        Canvas(it).drawRoundRect(0f, 0f, image.width.toFloat(), image.height.toFloat(), radius * image.width, radius * image.width, paint)
    }
    private fun cover(song: Board.Song, radius: Float): Bitmap { val image = song.cover ?: blank; return covers.getOrPut(image to (radius * 1000).toInt()) { rounded(image, radius) } }
    /** For songs without a cover: a note on dark glass. */
    private val blank: Bitmap by lazy {
        val side = (72 * density).roundToInt()
        Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { image ->
            val canvas = Canvas(image)
            canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, side / 2f, side.toFloat(), 0xFF3A3C42.toInt(), 0xFF1B1C1F.toInt(), Shader.TileMode.CLAMP) })
            val edge = (side * 0.28f).toInt()
            context.getDrawable(R.drawable.w_note)?.mutate()?.apply { setBounds(edge, edge, side - edge, side - edge); alpha = 120; draw(canvas) }
        }
    }

    // MARK: Now playing

    fun now(board: Board, size: SizeF): RemoteViews {
        val now = board.now ?: return room(size, null, "music", nothing(board, size), entrance)
        val w = size.width; val h = size.height
        val isLine = h < 116
        val isSmall = !isLine && w < 220
        // Nothing to list, or no room for it: then the cover gets the place.
        val isPoster = h >= 270 && (isSmall || h >= 340 && board.next.isEmpty())
        val face = views(when { isLine -> R.layout.widget_now_line; isPoster -> R.layout.widget_now_poster; isSmall -> R.layout.widget_now_small
            h < 200 -> R.layout.widget_now_medium; h < 340 -> R.layout.widget_now_tall; else -> R.layout.widget_now_large })
        val hasKeys = !isSmall || isPoster && w >= 150
        // Beside the cover there'd be no room for the title and a heart.
        val hasHeart = isPoster || !isSmall && w >= 300
        val big = if (isLine) 14f else if (isSmall) 15f else if (h < 200 || !hasHeart) 16f else 18f
        face.setImageViewBitmap(R.id.cover, cover(now.song, if (isLine || isSmall && !isPoster) 0.18f else 0.12f))
        face.words(R.id.title, now.song.title, big)
        face.words(R.id.artist, now.song.artist, big - 2.5f)
        face.show(R.id.artist, now.song.artist.isNotEmpty() && (!isLine || h >= 66))
        face.setImageViewResource(R.id.toggle, if (now.isPlaying) R.drawable.w_pause else R.drawable.w_play)
        face.button(R.id.toggle, "toggle", if (now.isPlaying) "Pause" else "Play")
        face.show(R.id.progress, now.length > 0 && !(isLine && h < 80) && !(isSmall && h < 150))
        if (now.length > 0) face.setProgressBar(R.id.progress, 1000, part(now), false)
        if (!isSmall || isPoster) {
            face.button(R.id.previous, "previous", "Previous song"); face.button(R.id.next, "next", "Next song")
            face.show(R.id.previous, if (isLine) w >= 330 else hasKeys); face.show(R.id.next, if (isLine) w >= 280 else hasKeys)
        }
        if (isLine) face.show(R.id.cover, w >= 230)
        if (!isLine && !isSmall && h < 340) face.setInt(R.id.cover, "setMaxWidth", (min(w * if (hasHeart) 0.42f else 0.36f, 190f) * density).toInt())
        if (!isLine && (!isSmall || isPoster)) {
            face.setImageViewResource(R.id.like, if (now.isLiked) R.drawable.sign_liked else R.drawable.w_like)
            face.show(R.id.like, hasHeart)
            face.button(R.id.like, "like", if (now.isLiked) "Remove from liked songs" else "Like")
        }
        if (isPoster || !isLine && !isSmall && h >= 200) times(face, now)
        if (h >= 340 && !isPoster) {
            // As many as there's room for, each high enough for a finger.
            val songs = board.next.take(((h - 256) / 46).toInt().coerceIn(1, 6))
            list(face, songs) { "jump:" + it.id }
        }
        return room(size, now.song.tint, "player", face, entrance)
    }
    /** Only what goes on with the time. */
    fun time(now: Board.Now) = views(entrance).apply { setProgressBar(R.id.progress, 1000, part(now), false); setTextViewText(R.id.time, clock(now.time)) }
    private fun part(now: Board.Now) = (now.time / now.length * 1000).toInt().coerceIn(0, 1000)
    private fun times(face: RemoteViews, now: Board.Now) {
        // The launcher counts by itself, as long as a second is a second.
        val counts = now.isMoving && now.length > 0 && now.speed == 1f
        face.show(R.id.times, now.length > 0); face.show(R.id.clock, counts); face.show(R.id.time, !counts)
        if (counts) face.setChronometer(R.id.clock, now.began, null, true)
        face.words(R.id.time, clock(now.time), 11f); face.words(R.id.length, clock(now.length), 11f)
        face.setTextViewTextSize(R.id.clock, TypedValue.COMPLEX_UNIT_DIP, 11 * letters)
    }
    private fun clock(seconds: Double): String { val all = max(0, seconds.toInt()); return if (all >= 3600) "%d:%02d:%02d".format(Locale.ROOT, all / 3600, all / 60 % 60, all % 60) else "%02d:%02d".format(Locale.ROOT, all / 60, all % 60) }

    private fun list(face: RemoteViews, songs: List<Board.Song>, word: (Board.Song) -> String) {
        face.removeAllViews(R.id.list)
        for (song in songs) face.addView(R.id.list, views(R.layout.widget_song).apply {
            setImageViewBitmap(R.id.cover, cover(song, 0.2f))
            words(R.id.title, song.title, 14f); words(R.id.artist, song.artist, 12f)
            show(R.id.artist, song.artist.isNotEmpty())
            button(R.id.song, word(song), "Play ${song.title}" + if (song.artist.isEmpty()) "" else " by ${song.artist}")
        })
    }

    // MARK: The record player

    internal fun vinyl(board: Board, size: SizeF, look: Turntable.Look?): RemoteViews {
        val now = board.now
        val w = size.width; val h = size.height
        val shape = shape(size)
        if (now == null || look == null || shape == null) return now(board, size)
        val face = views(LAYOUTS.getValue(shape)[look.way.ordinal])
        // Beside the words the record may have to be a little smaller than the widget is high.
        val side = if (shape == Shape.wide) beside(size) else h
        if (shape == Shape.wide) {
            val above = (h - side) / 2; val margin = if (h < 120) (h - 92) / 2 else 14 + minOf(above, maxOf(0f, h - 150) / 2)
            fun dots(dp: Float) = (dp * density).roundToInt()
            face.setViewPadding(R.id.record, dots(above / 2), dots(above), 0, dots(above)); face.setViewPadding(R.id.words, 0, dots(margin), dots(14f), dots(margin))
        }
        face.setImageViewBitmap(R.id.tint, glow(size, now.song.tint))
        face.setOnClickPendingIntent(android.R.id.background, door("player"))
        face.setImageViewBitmap(R.id.plate, look.plate); face.setImageViewBitmap(R.id.disc, look.disc); face.setImageViewBitmap(R.id.light, look.light)
        if (look.way == Turntable.Way.next || look.way == Turntable.Way.again) { face.show(R.id.leaving, look.old != null); if (look.old != null) face.setImageViewBitmap(R.id.old, look.old) }
        needle(face, look)
        val big = if (shape == Shape.small) 14f else if (shape == Shape.tall && w >= 300) 18f else 16f
        face.words(R.id.title, now.song.title, big)
        face.words(R.id.artist, now.song.artist, big - 2.5f)
        face.show(R.id.artist, now.song.artist.isNotEmpty())
        face.setImageViewResource(R.id.toggle, if (now.isPlaying) R.drawable.w_pause else R.drawable.w_play)
        face.button(R.id.toggle, "toggle", if (now.isPlaying) "Pause" else "Play")
        if (shape == Shape.small) return face
        face.show(R.id.progress, now.length > 0 && (shape == Shape.tall || h >= 132))
        if (now.length > 0) face.setProgressBar(R.id.progress, 1000, part(now), false)
        face.button(R.id.previous, "previous", "Previous song"); face.button(R.id.next, "next", "Next song")
        // What's left of the width when the record, or the title, has what it needs.
        val rest = if (shape == Shape.wide) w - side else w - 120
        face.show(R.id.previous, rest >= if (shape == Shape.wide) 150 else 130)
        face.setImageViewResource(R.id.like, if (now.isLiked) R.drawable.sign_liked else R.drawable.w_like)
        face.show(R.id.like, rest >= if (shape == Shape.wide) 120 else 175)
        face.button(R.id.like, "like", if (now.isLiked) "Remove from liked songs" else "Like")
        return face
    }
    /** Only what goes on with the time. It has to be the same layout, or the record would begin anew. */
    internal fun moved(now: Board.Now, size: SizeF, look: Turntable.Look, isOther: Boolean): RemoteViews {
        val face = views(LAYOUTS[shape(size) ?: return time(now)]!![look.way.ordinal])
        if (now.length > 0) face.setProgressBar(R.id.progress, 1000, part(now), false)
        if (isOther) face.setImageViewBitmap(ARMS[look.hand], look.arm)
        if (look.old == null && (look.way == Turntable.Way.next || look.way == Turntable.Way.again)) face.show(R.id.leaving, false)
        return face
    }
    /** Nothing when there's no room for a record. */
    private fun shape(size: SizeF) = if (size.height < 100) null else if (beside(size) >= size.height * 0.73f) Shape.wide else if (size.height >= 220 && size.width >= 190) Shape.tall else Shape.small
    /** How large the record can be when the words have their place beside it. */
    private fun beside(size: SizeF) = minOf(size.height, (size.width - 166) / 0.93f)
    private fun needle(face: RemoteViews, look: Turntable.Look) {
        if (look.way == Turntable.Way.play || look.way == Turntable.Way.rest) for (n in HANDS.indices) face.show(HANDS[n], n == look.hand)
        face.setImageViewBitmap(ARMS[look.hand], look.arm)
    }
    @Suppress("EnumEntryName") private enum class Shape { wide, tall, small }

    /** Before the first song, or after the queue was cleared. */
    private fun nothing(board: Board, size: SizeF): RemoteViews {
        val choice = listOf(Quick.mix, Quick.liked, Quick.phone).firstOrNull { it in board.ready }
        return hint(size, R.drawable.w_note, "Nothing is playing", if (choice == null) "Tap to find some music" else null, choice)
    }
    private fun hint(size: SizeF, sign: Int, title: String, words: String?, choice: Quick? = null): RemoteViews {
        if (size.height < 116) return views(R.layout.widget_hint_line).apply {
            setImageViewResource(R.id.sign, sign)
            words(R.id.title, title, 14f)
            show(R.id.pill, choice != null)
            if (choice != null) button(R.id.pill, "choice:" + choice.name, "Play ${choice.choice!!.title.lowercase()}")
        }
        return views(R.layout.widget_hint).apply {
            setImageViewResource(R.id.sign, sign)
            words(R.id.title, title, if (size.width < 220) 15f else 17f)
            show(R.id.words, words != null); show(R.id.pill, choice != null)
            if (words != null) words(R.id.words, words, 12.5f)
            if (choice != null) { setImageViewResource(R.id.pill_sign, choice.sign); words(R.id.pill_name, choice.title, 14f)
                button(R.id.pill, "choice:" + choice.name, "Play ${choice.choice!!.title.lowercase()}") }
        }
    }

    /** One round button with the cover in it, which turns with the music, and the song's progress around it. */
    internal fun play(board: Board, size: SizeF, look: Turntable.Look?): RemoteViews {
        val now = board.now; val side = min(size.width, size.height)
        val face = if (now == null) views(R.layout.widget_disc).apply { setImageViewBitmap(R.id.cover, disc(null, side)) } else ring(now, size, look).apply { setImageViewBitmap(R.id.cover, round(now.song, side, look?.lies ?: 0f)) }
        face.setImageViewResource(R.id.toggle, if (now == null) R.drawable.w_note else if (now.isPlaying) R.drawable.w_pause else R.drawable.w_play)
        if (now == null && Quick.mix !in board.ready) { face.setOnClickPendingIntent(R.id.toggle, door("music")); face.setContentDescription(R.id.toggle, "Open Transformer") }
        else face.button(R.id.toggle, "toggle", if (now?.isPlaying == true) "Pause ${now.song.title}" else if (now != null) "Play ${now.song.title}" else "Play my mix")
        return face
    }
    internal fun ring(now: Board.Now, size: SizeF, look: Turntable.Look?) = views(ROUNDS[look?.way?.ordinal ?: 0]).apply { setImageViewBitmap(R.id.ring, disc(now, min(size.width, size.height))) }
    private fun room(side: Float) = (side.coerceIn(40f, 160f) * density).roundToInt()
    private val edge get() = 3.5f * density
    /** The cover as a round plate, a little darker, so that the sign on it can be read. */
    private fun round(song: Board.Song, side: Float, angle: Float): Bitmap {
        val room = room(side); val middle = room / 2f; val inner = middle - edge * 2.2f
        val image = Bitmap.createBitmap(room, room, Bitmap.Config.ARGB_8888)
        val cover = song.cover ?: return image
        val canvas = Canvas(image); val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val place = Matrix().apply { setScale(inner * 2 / cover.width, inner * 2 / cover.height); postTranslate(middle - inner, middle - inner); postRotate(angle, middle, middle) }
        paint.shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(place) }
        canvas.drawCircle(middle, middle, inner, paint)
        paint.shader = null; paint.color = 0x73000000
        canvas.drawCircle(middle, middle, inner, paint)
        return image
    }
    /** What's under it, and the line around it. */
    private fun disc(now: Board.Now?, side: Float): Bitmap {
        val room = room(side)
        val image = Bitmap.createBitmap(room, room, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val middle = room / 2f
        val wide = edge
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, room.toFloat(), 0xFF24262A.toInt(), 0xFF0C0D0F.toInt(), Shader.TileMode.CLAMP)
        canvas.drawCircle(middle, middle, middle, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = wide
        paint.strokeCap = Paint.Cap.ROUND
        val ring = RectF(wide, wide, room - wide, room - wide)
        paint.color = 0x33FFFFFF
        canvas.drawOval(ring, paint)
        if (now != null && now.length > 0) { paint.color = 0xFFFFFFFF.toInt(); canvas.drawArc(ring, -90f, (now.time / now.length * 360).toFloat().coerceIn(1f, 360f), false, paint) }
        return image
    }

    // MARK: Mixes

    fun mixes(board: Board, size: SizeF): RemoteViews {
        val mixes = board.mixes
        if (mixes.isEmpty()) return room(size, null, "music", hint(size, R.drawable.w_stack, "Your mixes", "Choose a few artists in the app and your mixes appear here."))
        val face = views(R.layout.widget_mixes)
        val w = size.width - 28; val h = size.height - 28
        val hasTitle = size.height >= 150 && size.width >= 220
        val head = if (hasTitle) 28 * letters else 0f
        face.show(R.id.heading, hasTitle)
        face.setTextViewTextSize(R.id.heading, TypedValue.COMPLEX_UNIT_DIP, 14 * letters)
        // Cards about as wide as they are high.
        val rows = if (h - head >= 230 && mixes.size > 2) 2 else 1
        val high = (h - head - (rows - 1) * 10) / rows
        val fit = ((w + 10) / (high.coerceIn(90f, 190f) + 10)).roundToInt().coerceIn(1, 4)
        val columns = min(fit, if (rows == 2) (mixes.size + 1) / 2 else mixes.size)
        val card = SizeF((w - (columns - 1) * 10) / columns, high)
        face.show(R.id.more, rows == 2)
        for ((row, id) in listOf(R.id.list, R.id.more).withIndex()) {
            face.removeAllViews(id)
            if (row < rows) mixes.drop(row * columns).take(columns).forEachIndexed { n, mix -> face.addView(id, card(mix, card, n == 0)) }
        }
        return room(size, null, "music", face)
    }
    private fun card(mix: Board.Mix, size: SizeF, isFirst: Boolean) = views(if (isFirst) R.layout.widget_mix else R.layout.widget_mix_next).apply {
        setImageViewBitmap(R.id.cover, fan(mix, size))
        words(R.id.title, mix.title, (min(size.width, size.height) * 0.115f).coerceIn(12f, 17f))
        setImageViewResource(R.id.sign, if (mix.plays) R.drawable.w_play else R.drawable.w_stack)
        // On narrow ones the name needs the room.
        show(R.id.sign, size.width >= 108)
        if (mix.plays) button(R.id.tap, "mix:" + mix.id, "Play ${mix.title}") else { setOnClickPendingIntent(R.id.tap, door("show:" + mix.id)); setContentDescription(R.id.tap, mix.title) }
    }
    /** The fanned covers from the app. */
    private fun fan(mix: Board.Mix, size: SizeF): Bitmap {
        val scale = min(density, 2f)
        val w = max(1, (size.width * scale).roundToInt()); val h = max(1, (size.height * scale).roundToInt())
        val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawColor(0xFF141518.toInt())
        val tint = mix.covers.firstOrNull()?.tint ?: Board.TINT
        fun fill(shader: Shader) { paint.shader = shader; canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint); paint.shader = null }
        fill(RadialGradient(w * 0.1f, 0f, 200 * scale, tint or 0xFF000000.toInt(), tint and 0xFFFFFF, Shader.TileMode.CLAMP))
        fill(RadialGradient(w.toFloat(), h.toFloat(), 150 * scale, (tint and 0xFFFFFF) or 0x73000000, tint and 0xFFFFFF, Shader.TileMode.CLAMP))
        val side = min(w, h).toFloat()
        val big = side * 0.44f
        for (n in mix.covers.indices.reversed().filter { it < 3 }) {
            canvas.save()
            canvas.translate(w / 2f + side * PLACES[n].first, h * 0.36f + side * PLACES[n].second)
            canvas.rotate(TURNS[n])
            val box = RectF(-big / 2, -big / 2, big / 2, big / 2)
            // A soft shadow, painted, because a real one isn't drawn in here.
            for (k in 4 downTo 1) { paint.color = 0x16000000; canvas.drawRoundRect(RectF(box).apply { inset(-k * scale, -k * scale); offset(0f, 2 * scale) }, side * 0.06f, side * 0.06f, paint) }
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawBitmap(cover(mix.covers[n], 0.11f), null, box, paint)
            canvas.restore()
        }
        fill(LinearGradient(0f, h * 0.45f, 0f, h.toFloat(), 0, 0xA6000000.toInt(), Shader.TileMode.CLAMP))
        return rounded(image, 16 * scale / w)
    }

    // MARK: New songs

    fun fresh(board: Board, size: SizeF): RemoteViews {
        val songs = board.fresh
        val first = songs.firstOrNull() ?: return room(size, null, "music", hint(size, R.drawable.w_bolt, "Just Out", "New songs of the artists you like come here by themselves."))
        val isSmall = size.width < 220
        val isLarge = !isSmall && (size.height >= 260 || size.width < 300)
        val face = views(if (isSmall) R.layout.widget_fresh_small else if (isLarge) R.layout.widget_fresh_large else R.layout.widget_fresh_medium)
        face.setTextViewTextSize(R.id.heading, TypedValue.COMPLEX_UNIT_DIP, 13 * letters)
        face.show(R.id.count, board.unseen > 0)
        face.words(R.id.count, "${min(99, board.unseen)}", 11f)
        if (!isLarge) {
            face.setImageViewBitmap(R.id.cover, cover(first, 0.14f))
            face.words(R.id.title, first.title, 14f); face.words(R.id.artist, first.artist, 12f)
            face.button(R.id.song, "fresh:" + first.id, "Play ${first.title} by ${first.artist}")
        }
        if (!isSmall) list(face, (if (isLarge) songs else songs.drop(1)).take(((size.height - if (isLarge) 60 else 28) / 46).toInt().coerceIn(1, 8))) { "fresh:" + it.id }
        return room(size, first.tint, "show:fresh", face)
    }

    // MARK: Quick buttons

    fun quick(board: Board, size: SizeF, chosen: List<Quick>): RemoteViews {
        val face = views(R.layout.widget_quick)
        val isWide = size.width >= 220
        val isHigh = size.height >= 130
        val edge = if (size.height < 84 || size.width < 150) 6f else 12f
        (edge * density).toInt().let { face.setViewPadding(R.id.quick, it, it, it, it) }
        val rest = Quick.entries.filter { it !in chosen }
        val rows = when { isWide && isHigh -> listOf(chosen, rest.take(4)); isWide -> listOf(chosen); isHigh -> chosen.chunked(2); else -> listOf(chosen.take(((size.width - edge * 2 + 10) / 54).toInt().coerceIn(1, 4))) }
        face.show(R.id.more, rows.size > 1)
        for ((n, id) in listOf(R.id.list, R.id.more).withIndex()) {
            face.removeAllViews(id)
            rows.getOrNull(n)?.forEachIndexed { place, quick -> face.addView(id, tile(board, quick, place == 0, hasName = size.height / rows.size >= 72)) }
        }
        return room(size, null, "music", face)
    }
    /** Music starts right here. Everything else, and what's empty still, opens the app. */
    private fun tile(board: Board, quick: Quick, isFirst: Boolean, hasName: Boolean) = views(if (isFirst) R.layout.widget_tile else R.layout.widget_tile_next).apply {
        setImageViewResource(R.id.sign, quick.sign)
        words(R.id.title, quick.title, 11f)
        show(R.id.title, hasName)
        act(R.id.tile, board, quick)
    }
    private fun RemoteViews.act(id: Int, board: Board, quick: Quick) { setContentDescription(id, quick.title); setOnClickPendingIntent(id, if (quick in board.ready) press("choice:" + quick.name) else door(quick.door)) }
    fun one(board: Board, size: SizeF, quick: Quick): RemoteViews = views(R.layout.widget_disc).apply {
        setImageViewBitmap(R.id.cover, disc(null, min(size.width, size.height)))
        setImageViewResource(R.id.toggle, quick.sign)
        act(R.id.toggle, board, quick)
    }

    private companion object {
        val TURNS = floatArrayOf(-5f, 7f, 16f)
        val PLACES = listOf(-0.09f to 0.03f, 0.09f to -0.02f, 0.23f to 0.01f)
        val ROUNDS = intArrayOf(R.layout.widget_round_still, R.layout.widget_round_rest, R.layout.widget_round_play, R.layout.widget_round_next, R.layout.widget_round_again)
        val HANDS = intArrayOf(R.id.hand_0, R.id.hand_1, R.id.hand_2); val ARMS = intArrayOf(R.id.arm_0, R.id.arm_1, R.id.arm_2)
        /** In the order of [Turntable.Way]. */
        val LAYOUTS = mapOf(
            Shape.wide to intArrayOf(R.layout.widget_vinyl_wide_still, R.layout.widget_vinyl_wide_rest, R.layout.widget_vinyl_wide_play, R.layout.widget_vinyl_wide_next, R.layout.widget_vinyl_wide_again),
            Shape.tall to intArrayOf(R.layout.widget_vinyl_tall_still, R.layout.widget_vinyl_tall_rest, R.layout.widget_vinyl_tall_play, R.layout.widget_vinyl_tall_next, R.layout.widget_vinyl_tall_again),
            Shape.small to intArrayOf(R.layout.widget_vinyl_small_still, R.layout.widget_vinyl_small_rest, R.layout.widget_vinyl_small_play, R.layout.widget_vinyl_small_next, R.layout.widget_vinyl_small_again))
    }
}

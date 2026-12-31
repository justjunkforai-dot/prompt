package com.transformer.anyformat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.transformer.anyformat.music.Board
import com.transformer.anyformat.music.Quick
import com.transformer.anyformat.music.QuickSetup
import com.transformer.anyformat.music.WidgetFaces
import com.transformer.anyformat.music.WidgetFeed
import java.io.File
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The widgets as a launcher draws them, in the sizes phones and tablets give them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = QuietApp::class, qualifiers = "w412dp-h915dp-420dpi")
class WidgetPictures {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var faces: WidgetFaces

    @Before fun begin() { faces = WidgetFaces(context) }

    private fun view(views: RemoteViews, size: SizeF): View {
        val density = context.resources.displayMetrics.density
        val parent = FrameLayout(context)
        val view = views.apply(context, parent)
        parent.addView(view, FrameLayout.LayoutParams(-1, -1))
        parent.measure(View.MeasureSpec.makeMeasureSpec((size.width * density).roundToInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((size.height * density).roundToInt(), View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        return parent
    }
    private fun draw(view: View, isRound: Boolean = false): Bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        // What the launcher does.
        if (!isRound) canvas.clipPath(Path().apply { val radius = context.resources.getDimension(R.dimen.widget_radius); addRoundRect(RectF(0f, 0f, view.width.toFloat(), view.height.toFloat()), radius, radius, Path.Direction.CW) })
        view.draw(canvas)
    }
    private fun save(name: String, image: Bitmap) { val file = File(System.getProperty("shots"), "$name.png").apply { parentFile!!.mkdirs() }; file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }; println("SHOT ${file.path}") }
    /** Several on a wallpaper. */
    private fun sheet(name: String, vararg rows: List<Pair<SizeF, (SizeF) -> RemoteViews>>) {
        val density = context.resources.displayMetrics.density
        val gap = (14 * density).roundToInt()
        val pictures = rows.map { row -> row.map { (size, face) -> val view = view(face(size), size); check(view, size, name); draw(view, isRound = size.width < 90) } }
        val wide = pictures.maxOf { row -> row.sumOf { it.width + gap } } + gap; val high = pictures.sumOf { row -> row.maxOf { it.height } + gap } + gap
        val image = Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, wide.toFloat(), high.toFloat(), 0xFF6F8FA8.toInt(), 0xFFD9B79A.toInt(), Shader.TileMode.CLAMP) })
        var y = gap
        for (row in pictures) { var x = gap; for (picture in row) { canvas.drawBitmap(picture, x.toFloat(), y.toFloat(), null); x += picture.width + gap }; y += row.maxOf { it.height } + gap }
        save(name, Bitmap.createScaledBitmap(image, wide / 2, high / 2, true))
    }
    /** Everything that can be tapped has a name, is big enough for a finger and lies inside. */
    private fun check(view: View, size: SizeF, name: String) {
        val density = context.resources.displayMetrics.density
        val spot = IntArray(2)
        fun look(view: View) {
            if (view.visibility != View.VISIBLE) return
            if (view.isClickable && view.id != android.R.id.background) {
                val w = view.width / density; val h = view.height / density
                assertTrue("$name $size: ${context.resources.getResourceEntryName(view.id)} is $w × $h", w >= 43.5f && h >= 43.5f)
                assertTrue("$name $size: ${context.resources.getResourceEntryName(view.id)} has no name", !view.contentDescription.isNullOrEmpty())
            }
            if (view.width > 0 && view.height > 0 && view.parent is View) {
                view.getLocationInWindow(spot)
                assertTrue("$name $size: ${view.javaClass.simpleName} hangs out at the bottom by ${(spot[1] + view.height) / density - size.height}", spot[1] + view.height <= size.height * density + 2)
            }
            if (view is android.view.ViewGroup) for (n in 0 until view.childCount) look(view.getChildAt(n))
        }
        look(view)
    }

    private val now = { size: SizeF -> faces.now(BOARD, size) }
    private val mixes = { size: SizeF -> faces.mixes(BOARD, size) }
    private val fresh = { size: SizeF -> faces.fresh(BOARD, size) }
    private val quick = { size: SizeF -> faces.quick(BOARD, size, Quick.usual) }
    private val one = { size: SizeF -> faces.one(BOARD, size, Quick.mix) }
    private val play = { size: SizeF -> faces.play(BOARD, size) }

    @Test fun theSong() = sheet("widget-now", listOf(SizeF(170f, 170f) to now, SizeF(360f, 170f) to now), listOf(SizeF(360f, 82f) to now, SizeF(170f, 82f) to now, SizeF(76f, 76f) to play), listOf(SizeF(360f, 280f) to now, SizeF(360f, 400f) to now), listOf(SizeF(250f, 230f) to now, SizeF(170f, 320f) to now))
    @Test fun theMixes() = sheet("widget-mixes", listOf(SizeF(170f, 170f) to mixes, SizeF(360f, 180f) to mixes), listOf(SizeF(360f, 380f) to mixes, SizeF(170f, 380f) to mixes), listOf(SizeF(600f, 200f) to mixes))
    @Test fun theNewSongs() = sheet("widget-fresh", listOf(SizeF(170f, 170f) to fresh, SizeF(360f, 180f) to fresh), listOf(SizeF(360f, 380f) to fresh, SizeF(250f, 180f) to fresh))
    @Test fun theButtons() = sheet("widget-quick", listOf(SizeF(360f, 90f) to quick, SizeF(170f, 170f) to quick), listOf(SizeF(360f, 180f) to quick, SizeF(76f, 76f) to one, SizeF(170f, 76f) to quick))
    @Test fun nothingYet() {
        val empty = Board(); val some = Board(ready = setOf(Quick.liked))
        sheet("widget-empty", listOf(SizeF(170f, 170f) to { faces.now(empty, it) }, SizeF(360f, 170f) to { faces.now(some, it) }), listOf(SizeF(360f, 82f) to { faces.now(some, it) }, SizeF(170f, 170f) to { faces.now(some, it) }, SizeF(76f, 76f) to { faces.play(empty, it) }),
            listOf(SizeF(170f, 170f) to { faces.mixes(empty, it) }, SizeF(360f, 180f) to { faces.fresh(empty, it) }), listOf(SizeF(360f, 400f) to { faces.now(BOARD.copy(next = emptyList(), now = BOARD.now!!.copy(isPlaying = false, isMoving = false, isLiked = false, song = Board.Song("x", "A title that is much too long to fit into any widget", "Somebody with a very long name & the band"))), it) }))
    }
    /** While a song plays only the line is sent on. It has to fit the widget that's there. */
    @Test fun onlyTheLineMoves() {
        for (size in listOf(SizeF(360f, 82f), SizeF(170f, 170f), SizeF(360f, 170f), SizeF(360f, 280f), SizeF(360f, 400f))) {
            val there = view(now(size), size)
            val room = there.findViewById<View>(android.R.id.background)
            assertEquals(368, there.findViewById<ProgressBar>(R.id.progress).progress)
            faces.time(BOARD.now!!.copy(time = 100.5)).reapply(context, room)
            assertEquals(500, there.findViewById<ProgressBar>(R.id.progress).progress)
            assertEquals("Harbour Lights", there.findViewById<TextView>(R.id.title).text.toString())
        }
        faces.ring(BOARD.now!!, SizeF(76f, 76f)).reapply(context, (view(play(SizeF(76f, 76f)), SizeF(76f, 76f)) as FrameLayout).getChildAt(0))
    }
    /** The sizes in between, small and large letters: nothing may be cut off or too small to hit. */
    @Test fun everySize() {
        for (letters in listOf(1f, 1.5f)) {
            context.resources.configuration.fontScale = letters
            faces = WidgetFaces(context)
            for (w in listOf(110f, 150f, 180f, 230f, 300f, 380f, 560f, 800f)) for (h in listOf(56f, 84f, 110f, 130f, 160f, 200f, 260f, 330f, 420f, 560f)) {
                val size = SizeF(w, h)
                if (w >= 120) check(view(now(size), size), size, "now")
                if (h >= 110) { check(view(mixes(size), size), size, "mixes"); check(view(fresh(size), size), size, "fresh"); check(view(faces.mixes(Board(), size), size), size, "no mixes") }
                check(view(quick(size), size), size, "quick"); check(view(faces.now(Board(ready = setOf(Quick.mix)), size), size), size, "nothing")
            }
        }
        context.resources.configuration.fontScale = 1f
    }
    /** What the launcher's list of widgets shows. */
    @Test fun previews() {
        for ((name, size, face) in listOf(Triple("now", SizeF(320f, 150f), now), Triple("mixes", SizeF(320f, 176f), mixes), Triple("fresh", SizeF(320f, 176f), fresh), Triple("quick", SizeF(320f, 84f), quick), Triple("one", SizeF(76f, 76f), one), Triple("play", SizeF(76f, 76f), play)))
            save("preview_$name", draw(view(face(size), size), isRound = size.width < 90))
    }

    /** All phones have to take it: Android allows a widget one and a half screens of pictures. */
    @Test fun itIsLight() {
        val sizes = listOf(SizeF(380f, 420f), SizeF(800f, 300f))
        for ((name, face) in listOf("now" to now, "mixes" to mixes, "fresh" to fresh)) {
            val views = RemoteViews(sizes.associateWith(face))
            val memory = RemoteViews::class.java.getMethod("estimateMemoryUsage").invoke(views) as Long
            println("CHECKED $name takes ${memory / 1024} kB of ${1080 * 2400 * 4 * 3 / 2 / 1024}")
            assertTrue("$name takes $memory", memory < 1080 * 2400 * 4 * 3 / 2 / 2)
        }
    }

    companion object {
        private fun picture(top: Int, bottom: Int, kind: Int): Bitmap = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = LinearGradient(0f, 0f, 60f, 300f, top, bottom, Shader.TileMode.CLAMP); canvas.drawPaint(paint); paint.shader = null
            paint.color = Color.argb(210, 255, 240, 215)
            when (kind) {
                0 -> { canvas.drawCircle(205f, 105f, 34f, paint); for (n in 0..5) { paint.color = Color.argb(60 + n * 22, 5, 30, 50); canvas.drawPath(Path().apply { moveTo(0f, 180f + n * 20); cubicTo(80f, 150f + n * 22, 170f, 215f + n * 14, 300f, 170f + n * 22); lineTo(300f, 300f); lineTo(0f, 300f); close() }, paint) } }
                1 -> { canvas.drawCircle(150f, 190f, 70f, paint); paint.color = bottom; canvas.drawRect(0f, 190f, 300f, 300f, paint) }
                2 -> { paint.style = Paint.Style.STROKE; paint.strokeWidth = 5f; for (n in 1..7) { paint.color = Color.argb(230 - n * 26, 255, 225, 240); canvas.drawCircle(150f, 300f, n * 36f, paint) } }
                3 -> { paint.color = Color.argb(70, 255, 255, 255); for (n in 0..4) canvas.drawRect(30f + n * 52, 250f - n * 42, 62f + n * 52, 300f, paint); paint.color = Color.argb(200, 255, 250, 230); canvas.drawCircle(80f, 80f, 26f, paint) }
                4 -> { paint.color = Color.argb(80, 255, 255, 255); for (n in 0..3) canvas.drawPath(Path().apply { moveTo(20f + n * 60, 300f); lineTo(90f + n * 60, 80f + n * 26); lineTo(150f + n * 60, 300f); close() }, paint) }
                else -> { canvas.drawCircle(150f, 130f, 62f, paint); paint.color = top; canvas.drawCircle(178f, 112f, 54f, paint) }
            }
        }
        private fun song(n: Int, title: String, artist: String, top: Long, bottom: Long): Board.Song { val cover = picture(top.toInt(), bottom.toInt(), n); return Board.Song("$n", title, artist, cover, WidgetFeed.tint(cover)) }
        val SONGS by lazy {
            listOf(song(0, "Harbour Lights", "Mila Storm", 0xFF1F6E9C, 0xFF0A2A45), song(1, "Morning Light", "Paper Boats", 0xFFF08A5C, 0xFFB33A4A), song(2, "Night Train", "The Long Way Home", 0xFF7A3AB8, 0xFF24104A),
                song(3, "Slow Summer", "Juno Park", 0xFFE0B04A, 0xFFA0622A), song(4, "Glass City", "North & Vale", 0xFF3AA08C, 0xFF123A48), song(5, "Paper Moon", "Elio", 0xFF9A4A72, 0xFF351A3C))
        }
        val BOARD by lazy {
            Board(Board.Now(SONGS[0], isPlaying = true, isMoving = true, isLiked = true, time = 74.0, length = 201.0, began = -74_000), SONGS.drop(1) + SONGS[0],
                listOf(Board.Mix("daily-1", "Daily Mix 1", listOf(SONGS[1], SONGS[3], SONGS[5]), true), Board.Mix("weekly", "Discover Weekly", listOf(SONGS[4], SONGS[0], SONGS[2]), true), Board.Mix("fresh", "Just Out", listOf(SONGS[2], SONGS[5], SONGS[1]), true), Board.Mix("album", "Daily Mix 2", listOf(SONGS[3], SONGS[4], SONGS[0]), false)),
                SONGS.reversed(), 3, Quick.entries.toSet() - Quick.often)
        }
    }
}

class WidgetSetupTest : ScreenTest() {
    private fun named(name: String) = SemanticsMatcher("does $name") { it.config.getOrNull(SemanticsActions.OnClick)?.label == name }
    private fun tap(name: String) { rule.onNode(named(name)).performClick(); rule.mainClock.advanceTimeBy(500) }

    @Test fun buttonsAreChosen() {
        var chosen: List<Quick>? = null
        shot("widget-setup") { QuickSetup(Quick.usual) { chosen = it } }
        // The second place gets what's in the first: the two swap.
        tap("Place 2, My mix"); tap("Search"); tap("Files")
        rule.onNode(named("Files")).assertIsSelected()
        rule.onNodeWithText("Done").performClick()
        assertEquals(listOf(Quick.mix, Quick.files, Quick.liked, Quick.link), chosen)
    }
}

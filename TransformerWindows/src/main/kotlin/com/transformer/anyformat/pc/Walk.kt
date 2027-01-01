@file:OptIn(ExperimentalComposeUiApi::class, androidx.compose.runtime.tooling.ComposeToolingApi::class)

package com.transformer.anyformat.pc

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.transformer.anyformat.core.App
import com.transformer.anyformat.MusicSamples
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.LocalMusic
import com.transformer.anyformat.music.Taste
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.ui.*
import java.awt.Rectangle
import java.awt.Robot
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Walks through the app like somebody with a mouse and a keyboard, and takes pictures: "Transformer.exe --walk folder", with -Dtransformer.samples=samples.
 * Everything is real, from the window to the clicks. Only the internet stays out of it.
 */
internal object Walk {
    private lateinit var window: ComposeWindow
    private lateinit var folder: File
    private val robot by lazy { Robot().apply { autoDelay = 12 } }
    private val problems = ArrayList<String>()
    /** What it has seen, for whoever reads about the walk. */
    private val notes = ArrayList<String>()
    private var count = 0

    /** Somebody else goes instead, with what [pretend] brings: for films of the app, see src/test/film. */
    var guide: (suspend (ComposeWindow) -> Unit)? = null

    fun start(window: ComposeWindow, folder: String, end: (Int) -> Unit) {
        this.window = window; this.folder = File(folder).apply { mkdirs() }
        App.scope.launch {
            try { delay(1500); walk(); (only - walked).forEach { problems += "nobody walked $it here" } } catch (e: CancellationException) { throw e } catch (e: Throwable) { problems += e.toString(); e.printStackTrace(); shot("problem") }
            File(this@Walk.folder, "walk.txt").writeText((if (problems.isEmpty()) "everything worked" else problems.joinToString("\n")) + "\n$count pictures\n" + notes.joinToString("") { it + "\n" })
            println("WALK " + if (problems.isEmpty()) "ok, $count pictures" else problems.joinToString(" | "))
            end(if (problems.isEmpty()) 0 else 1)
        }
    }
    /** Only shows the most important things, so that Java knows what will be needed. */
    fun learn(window: ComposeWindow, end: () -> Unit) {
        App.scope.launch {
            try {
                delay(2500)
                for (route in listOf(MusicRoute.Search, MusicRoute.Liked, MusicRoute.Recent, null)) { Library.music = listOfNotNull(route); delay(700) }
                Library.tab = Library.Tab.files; delay(900); Library.tab = Library.Tab.music
                Settings.isOpen = true; delay(900); Settings.isOpen = false
                Palette.toggle(); delay(700); Palette.toggle(); delay(500)
            } finally { end() }
        }
    }

    // MARK: Hands and eyes

    private fun nodes(): List<SemanticsNode> = window.semanticsOwners.flatMap { owner -> ArrayList<SemanticsNode>().also { all -> fun add(node: SemanticsNode) { all += node; node.children.forEach(::add) }; add(owner.unmergedRootSemanticsNode) } }
    private fun SemanticsNode.isCalled(name: String): Boolean = config.getOrNull(SemanticsProperties.TestTag) == name || config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == name } == true || config.getOrNull(SemanticsProperties.Text)?.any { it.text == name } == true
    private fun see(name: String): Rect? = nodes().filter { it.isCalled(name) }.map { it.boundsInWindow }.firstOrNull { it.width > 1 && it.height > 1 }
    private suspend fun find(name: String, seconds: Int = 8): Rect {
        // It has to have arrived where it belongs.
        var last: Rect? = null; var still = 0
        repeat(seconds * 10) { val at = see(name); still = if (at != null && at == last) still + 1 else 0; if (still == 3) return at!!; last = at; delay(70) }
        last?.let { return it }
        throw IllegalStateException("“$name” isn't there")
    }
    /** Turns the wheel. */
    private suspend fun roll(times: Int) { repeat(times) { robot.mouseWheel(3); delay(60) }; delay(900) }
    private suspend fun gone(name: String) { repeat(50) { if (see(name) == null) return; delay(100) }; problems += "“$name” didn't go away" }
    private val scale get() = window.graphicsConfiguration.defaultTransform.scaleX
    private suspend fun point(at: Rect, x: Float = 0.5f, y: Float = 0.5f) {
        val from = window.contentPane.locationOnScreen
        robot.mouseMove((from.x + (at.left + at.width * x) / scale).toInt(), (from.y + (at.top + at.height * y) / scale).toInt()); delay(90)
    }
    private suspend fun click(name: String, button: Int = InputEvent.BUTTON1_DOWN_MASK) { point(find(name)); robot.mousePress(button); delay(40); robot.mouseRelease(button); delay(550) }
    /** Pulls something somewhere, not faster than a hand would. */
    private suspend fun carry(name: String, to: Rect, during: suspend () -> Unit = {}) = pull(find(name), to, 0.2f, 0.5f, 0.5f, during)
    private suspend fun pull(from: Rect, to: Rect, x: Float, toX: Float, toY: Float, during: suspend () -> Unit = {}) {
        point(from, x); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); delay(80)
        val start = java.awt.MouseInfo.getPointerInfo().location; val window = window.contentPane.locationOnScreen
        val end = java.awt.Point((window.x + (to.left + to.width * toX) / scale).toInt(), (window.y + (to.top + to.height * toY) / scale).toInt())
        for (n in 1..24) { robot.mouseMove(start.x + (end.x - start.x) * n / 24, start.y + (end.y - start.y) * n / 24); delay(16) }
        delay(350); during(); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); delay(700)
    }
    private suspend fun press(vararg keys: Int) { keys.forEach(robot::keyPress); keys.reversed().forEach(robot::keyRelease); delay(550) }
    private suspend fun type(text: String) { for (c in text) { val key = KeyEvent.getExtendedKeyCodeForChar(c.code); if (c.isUpperCase()) robot.keyPress(KeyEvent.VK_SHIFT); robot.keyPress(key); robot.keyRelease(key); if (c.isUpperCase()) robot.keyRelease(KeyEvent.VK_SHIFT) }; delay(400) }
    private suspend fun rest() { point(Rect(0f, 0f, window.width.toFloat(), 4f), 0.55f); delay(500) }
    private suspend fun shot(name: String) {
        delay(250)
        val at = window.locationOnScreen
        ImageIO.write(robot.createMultiResolutionScreenCapture(Rectangle(at.x, at.y, window.width, window.height)).let { all -> all.resolutionVariants.maxBy { it.getWidth(null) } as java.awt.image.BufferedImage }, "png", File(folder, "%02d %s.png".format(++count, name)))
        println("SHOT $count $name")
        if (reaches) for (lost in runCatching { Reach.lost(nodes(), scale.toFloat()) }.getOrElse { listOf("didn't work: $it") }) if (said.add(lost.substringBefore(" at "))) println("REACH $name: $lost")
    }
    private val reaches = System.getProperty("transformer.reach") != null
    private val said = HashSet<String>()
    /** Faster than any hand: no picture is drawn between these keys. */
    private fun atOnce(vararg keys: Int) { for (key in keys) for (kind in listOf(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) {
        val to = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner ?: window
        java.awt.Toolkit.getDefaultToolkit().systemEventQueue.postEvent(KeyEvent(to, kind, System.currentTimeMillis(), 0, key, if (key == KeyEvent.VK_SPACE) ' ' else '\u001b', KeyEvent.KEY_LOCATION_STANDARD))
    } }
    private suspend fun check(what: String, holds: () -> Boolean) { repeat(40) { if (holds()) return; delay(100) }; problems += what; println("WRONG $what"); shot("wrong") }
    /** -Dtransformer.walk=home,files: only these. */
    private val only = System.getProperty("transformer.walk").orEmpty().split(',').filter { it.isNotEmpty() }
    private val walked = HashSet<String>()
    private suspend fun part(name: String, steps: suspend () -> Unit) {
        if (only.isNotEmpty() && name !in only) return
        walked += name
        try { steps() } catch (e: CancellationException) { throw e } catch (e: Throwable) { problems += "$name: ${e.message}"; println("WRONG $name: ${e.message}"); runCatching { shot("wrong $name") } }
        // Whatever is still open goes away.
        repeat(4) { if (Sheets.wants > 0 || Palette.isOpen || Player.isOpen) press(KeyEvent.VK_ESCAPE) }
    }

    // MARK: The way

    /** Mixes and playlists on the front page whose place for a cover is only grey. */
    private fun blank(): List<String> {
        val from = window.contentPane.locationOnScreen
        return nodes().mapNotNull { node -> node.config.getOrNull(SemanticsProperties.TestTag)?.takeIf { it.startsWith("jump-") || it == "spotlight" }?.let { it to node.boundsInWindow } }.filter { (_, at) -> at.width > 1 && at.height > 1 && at.bottom < window.height * scale - 110 * scale }.filter { (name, at) ->
            val (x, y) = if (name == "spotlight") at.right - at.height * 0.75f to at.center.y else at.left + at.height * 0.3f to at.top + at.height * 0.3f
            robot.getPixelColor((from.x + x / scale).toInt(), (from.y + y / scale).toInt()).let { maxOf(it.red, it.green, it.blue) < 48 && maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) < 12 }
        }.map { it.first }
    }

    /** Everything that comes from the internet, with songs that don't exist. */
    private suspend fun online() {
        pretend()
        part("front") { find("front"); delay(1800); rest(); shot("front"); point(Rect(700f, 600f, 710f, 610f)); repeat(7) { robot.mouseWheel(3); delay(60) }; delay(900); shot("front below"); repeat(9) { robot.mouseWheel(3); delay(60) }; delay(900); shot("front further below")
            // Covers that were out of sight are there again when somebody comes back.
            repeat(18) { robot.mouseWheel(-3); delay(60) }; delay(2500); shot("front again"); blank().let { if (it.isNotEmpty()) { problems += "covers that didn't come back: $it"; println("WRONG covers that didn't come back: $it") } } }
        part("album") { Library.music = listOf(MusicRoute.Page(MusicSamples.album(4))); delay(2200); shot("album") }
        part("artist") { Library.music = listOf(MusicRoute.Page(MusicSamples.artist(1))); delay(2200); shot("artist") }
        part("under") {
            // What's half under the bar opens like everything else, and what's under it stays closed.
            Library.music = listOf(MusicRoute.Page(MusicSamples.artist(1))); if (Player.tune == null) Player.play(LocalMusic.known.values.toList()); val bar = find("bar"); delay(2200)
            fun cut() = nodes().filter { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("card-") == true }.map { Rect(it.positionInWindow, androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())) }.firstOrNull { it.width > 40 && it.top < bar.top - 14 * scale && it.bottom > bar.bottom + 4 * scale }
            suspend fun press(up: Float): Pair<Int, Int> { point(Rect(700f, 400f, 710f, 410f)); for (n in 0 until 12) { if (cut() != null) break; robot.mouseWheel(1); delay(1100) }
                val card = cut() ?: throw IllegalStateException("no card is half under the bar $bar: " + nodes().filter { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("card-") == true }.map { it.boundsInWindow }); val before = Player.queue.size
                point(Rect(card.left, bar.top, card.right, bar.top), 0.4f).let { val at = java.awt.MouseInfo.getPointerInfo().location; robot.mouseMove(at.x, at.y - up.toInt()); delay(200) }
                robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); delay(250); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); delay(1500); return Library.music.size to Player.queue.size - before }
            press(-5f).let { (pages, more) -> shot("clicked on the bar"); if (pages != 1 || more != 0) { problems += "a click on the bar went through it: $pages pages, $more more songs"; println("WRONG a click on the bar went through it: $pages pages, $more more songs") } }
            Library.music = emptyList(); delay(900); Library.music = listOf(MusicRoute.Page(MusicSamples.artist(1))); delay(2200)
            press(8f).let { (pages, more) -> shot("clicked right above the bar"); if (pages != 2 || more != 0) { problems += "a click right above the bar: $pages pages, $more more songs"; println("WRONG a click right above the bar: $pages pages, $more more songs") } }
            // Whoever walks with the keys afterwards still sees where they are.
            Library.music = listOf(MusicRoute.Liked); delay(1500); click("side-liked-songs"); val first = find("tune-Morning Light").top; repeat(90) { robot.keyPress(KeyEvent.VK_TAB); robot.keyRelease(KeyEvent.VK_TAB); delay(25) }; delay(900); shot("walked with keys")
            check("keys bring into sight what they're on") { nodes().filter { it.config.getOrNull(SemanticsProperties.Focused) == true && it.size.height < 200 * scale }.any { it.positionInWindow.y >= 0 && it.positionInWindow.y + it.size.height <= window.contentPane.height * scale } && see("tune-Morning Light")?.let { it.top < first - 20 } != false }
        }
        part("looking") { click("side-search"); delay(900); shot("search"); type("mila"); press(KeyEvent.VK_ENTER); delay(1800); shot("found")
            val row = nodes().filter { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("tune-") == true }.map { it.boundsInWindow }.filter { it.height > 1 }.minBy { it.top }
            point(row, 0.3f); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); delay(40); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); check("a click on a song leaves the field") { Player.tune != null && Keys.typing == 0 }; shot("a song from the search") }
        part("many") { click("side-liked-songs"); delay(1500); shot("many songs"); point(find("tune-Morning Light")); roll(8); shot("many songs below")
            // What lies under the bar at the top can't be read, so a click up there isn't meant for it. The wheel still is.
            val u = scale.toFloat(); val before = Player.tune?.id
            fun first() = nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("tune-") == true && node.boundsInWindow.let { it.height > 1 && it.top > 100 * u } }?.let { "${it.config[SemanticsProperties.TestTag]} ${it.boundsInWindow.top.toInt()}" }
            fun under(y: Int) = nodes().any { node -> node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("tune-") == true && node.boundsInWindow.let { it.top < y * u && it.bottom > y * u } }
            for (y in listOf(8, 22, 38)) { for (n in 0 until 12) if (!under(y)) { robot.mouseWheel(1); delay(400) }; check("a song lies under the bar") { under(y) }; point(Rect(560 * u, y * u, 620 * u, (y + 2) * u)); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); delay(40); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); delay(700); check("a click on the bar at the top, $y down, doesn't play what's underneath") { Player.tune?.id == before } }
            val was = first(); repeat(3) { robot.mouseWheel(-3); delay(60) }; delay(900); check("the wheel turns the page up there, too") { first() != was } }
        part("mix") { Library.music = listOf(MusicRoute.MixOf("daily1")); delay(1800); shot("mix") }
    }

    /** What's really out there. Sites don't trust computers in data centres, so a song that doesn't play here is worth a note, but it's no mistake of the app. */
    private suspend fun real() {
        part("home") { find("front"); for (n in 0 until 300) { if (see("Trending") != null) break; delay(100) }; delay(4000); rest(); shot("real home"); point(find("front"), 0.5f, 0.6f); repeat(9) { robot.mouseWheel(3); delay(60) }; delay(3000); shot("real home below") }
        part("YouTube") { press(KeyEvent.VK_CONTROL, KeyEvent.VK_K); find("palette"); type("daft punk get lucky"); delay(5000); shot("real palette"); press(KeyEvent.VK_ENTER); delay(4000); if (Player.tune == null) click("Play"); plays("YouTube") }
        part("player") { press(KeyEvent.VK_F); delay(3500); shot("real player"); press(KeyEvent.VK_Y); delay(6000); shot("real lyrics") }
        part("covers") {
            // Songs the app picks by itself, and whether their covers come.
            if (!Player.isOpen) press(KeyEvent.VK_F); press(KeyEvent.VK_Q)
            // The app picks when the first song plays, and that one may not play here.
            if (Player.comingUp.isEmpty()) Player.plan(asked = true)
            for (n in 0 until 200) { if (Player.comingUp.size > 3) break; delay(100) }
            delay(5000); shot("real queue")
            val some = Player.comingUp.take(8).map { it.tune }
            val without = some.filter { com.transformer.anyformat.ui.Covers.ready(it, (44 * scale).toInt()) == null }
            notes += "covers in the queue: ${some.size - without.size} of ${some.size}"
            for (tune in without.take(4)) {
                val answer = withContext(Dispatchers.IO) { runCatching { (java.net.URL(tune.cover(96) ?: tune.stills(96).first()).openConnection() as java.net.HttpURLConnection).let { "${it.responseCode} ${it.contentType}" } }.getOrElse { "$it" } }
                notes += "no cover: “${tune.title}” ${tune.kind} ${tune.source} ${tune.art} -> $answer"
            }
            press(KeyEvent.VK_ESCAPE)
        }
        part("SoundCloud") { look("SoundCloud", "lofi"); plays("SoundCloud") }
        part("radio") { look("Radio stations", "jazz"); plays("radio") }
    }
    private suspend fun look(where: String, what: String) {
        Player.pause(); Player.isOpen = false; delay(900); click("side-search"); delay(900); click(where); click("music-field"); press(KeyEvent.VK_CONTROL, KeyEvent.VK_A); type(what); press(KeyEvent.VK_ENTER)
        var first: Rect? = null
        for (n in 0 until 300) { first = nodes().filter { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("tune-") == true }.map { it.boundsInWindow }.filter { it.height > 1 }.minByOrNull { it.top }; if (first != null) break; delay(100) }
        delay(3000); shot("real $where")
        val at = first ?: return run { notes += "$where: found nothing for “$what”" }
        point(at, 0.3f); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); delay(40); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
    }
    private suspend fun plays(where: String) {
        val began = System.nanoTime(); val seconds = { (System.nanoTime() - began) / 100_000_000 / 10.0 }
        var started: Double? = null
        while (seconds() < 100) {
            if (Player.isPlaying && !Player.isLoading && Player.now > 0.2) { val before = Player.now; if (started == null) started = seconds(); delay(5000); if (Player.now - before > 4) { notes += "$where: “${Player.tune?.title}” plays, ${Player.format}, after $started seconds"; shot("real $where plays"); return } }
            delay(100)
        }
        notes += "$where: “${Player.tune?.title}” doesn't play. ${Player.notice.orEmpty()} ${Player.problem?.let { "$it" }.orEmpty()} loading=${Player.isLoading} at=${Player.now}"; shot("real $where silent")
    }

    /** A site that doesn't exist, with everything that's on a real one. */
    fun pretend(mixes: List<com.transformer.anyformat.music.Mix> = MusicSamples.mixes.take(2) + MusicSamples.mixes.drop(4)) {
        com.transformer.anyformat.ui.Covers.stub = MusicSamples::cover
        com.transformer.anyformat.core.Downloader.stub = { name, about -> MusicSamples.site(name, about.toString()) }
        MusicFront.replace(MusicSamples.front)
        val time = java.time.ZonedDateTime.now()
        val week = time.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR) * 100 + time.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        val page = ForYou.Page("${time.year * 10000 + time.monthValue * 100 + time.dayOfMonth}", "$week", 100, mixes, MusicSamples.mixes[2], MusicSamples.mixes[3], MusicSamples.songs(16, 2), Taste.moment(System.currentTimeMillis()), listOf(MusicSamples.because))
        val field = ForYou.javaClass.getDeclaredField("page\$delegate").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") (field.get(ForYou) as androidx.compose.runtime.MutableState<ForYou.Page>).value = page
        MusicStore.replace(MusicStore.Contents(liked = MusicSamples.songs(41), recent = MusicSamples.songs(18, 5), saved = List(4) { MusicSamples.album(it) } + MusicSamples.artist(2) + MusicSamples.list(3), playlists = listOf("Late night drive" to 3, "Sunday kitchen" to 9, "Focus" to 14, "Gym" to 20, "Rainy days" to 6, "Best of 2026" to 11).mapIndexed { n, (name, from) -> MusicStore.Playlist("p$n", name, MusicSamples.songs(9 + n * 3, from)) }))
    }

    private suspend fun walk() {
        val who = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
        // The keyboard belongs to the app from the very first moment on, before anybody has clicked anywhere. Only a desktop without anything on it gives it to no window.
        // Windows remembers a key that an earlier walk never let go of.
        for (key in listOf(KeyEvent.VK_SHIFT, KeyEvent.VK_CONTROL, KeyEvent.VK_ALT)) robot.keyRelease(key)
        window.toFront(); delay(600); notes += "the keyboard: ${who.focusOwner?.javaClass?.simpleName}, in front: ${window.isFocused}"
        if (!window.isFocused) { window.requestFocus(); rest(); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); delay(40); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); delay(300) }
        guide?.let { return it(window) }
        part("first keys") { press(KeyEvent.VK_CONTROL, KeyEvent.VK_K); find("palette") }
        part("the frame") { window.requestFocus(); check("the bare frame hands the keyboard on") { who.focusOwner != null && who.focusOwner !is java.awt.Window }; press(KeyEvent.VK_CONTROL, KeyEvent.VK_K); find("palette") }
        part("its letters") { check("the thread for windows knows the app's files") { Thread.currentThread().contextClassLoader != null } }
        if (com.transformer.anyformat.core.Wished.isReal) return real()
        if ("online" in com.transformer.anyformat.core.Wished.all) return online()
        val songs = LocalMusic.known.values.sortedBy { it.title }
        if (songs.isNotEmpty() && MusicStore.all.playlists.isEmpty()) {
            MusicStore.like(songs); songs.forEach(MusicStore::played)
            MusicStore.makePlaylist("Night drive", songs); MusicStore.makePlaylist("Sunday morning", songs.reversed()); MusicStore.makePlaylist("Focus")
        }
        part("home") { find("front"); delay(1200); rest(); shot("home") }
        part("liked") { click("side-liked-songs"); find("tune-Harbour"); shot("liked"); click("tune-Harbour"); check("a click on a song plays it") { Player.tune?.title == "Harbour" && Player.isPlaying }; delay(1200); shot("playing"); val before = Player.now; delay(1500); check("the song goes on") { Player.now > before + 0.7 } }
        part("menu") { click("tune-Morning Light", InputEvent.BUTTON3_DOWN_MASK); check("a right click opens a menu") { Sheets.menus > 0 }; shot("menu"); press(KeyEvent.VK_ESCAPE); check("Esc closes it") { Sheets.wants == 0 }
            // Nobody waits until a menu has faded away.
            click("tune-Morning Light", InputEvent.BUTTON3_DOWN_MASK); val was = Player.isPlaying; atOnce(KeyEvent.VK_ESCAPE, KeyEvent.VK_SPACE); if (Player.tune != null) { check("the next key counts right away") { Player.isPlaying != was }; press(KeyEvent.VK_SPACE) } }
        part("panel") { press(KeyEvent.VK_Q); find("panel"); delay(600); shot("queue"); press(KeyEvent.VK_Y); delay(900); shot("lyrics beside"); press(KeyEvent.VK_Y); gone("panel") }
        part("player") { press(KeyEvent.VK_F); delay(1500); shot("player"); press(KeyEvent.VK_Y); delay(1500); shot("player lyrics"); press(KeyEvent.VK_Q); delay(1300); shot("player queue"); press(KeyEvent.VK_Q); press(KeyEvent.VK_ESCAPE); check("Esc closes the player") { !Player.isOpen } }
        part("keys") { if (Player.tune == null) { Player.play(songs); check("it plays") { Player.isPlaying } }; press(KeyEvent.VK_SPACE); check("Space pauses") { !Player.isPlaying }; press(KeyEvent.VK_SPACE); check("Space plays on") { Player.isPlaying }; val old = Player.tune?.id; press(KeyEvent.VK_CONTROL, KeyEvent.VK_RIGHT); check("Ctrl and the arrow play the next song") { Player.tune?.id != old } }
        part("palette") { press(KeyEvent.VK_CONTROL, KeyEvent.VK_K); find("palette"); delay(300); shot("palette"); type("night"); delay(500); shot("palette typed"); press(KeyEvent.VK_ENTER); check("Enter goes to the playlist") { Library.music.lastOrNull() is MusicRoute.Playlist }; delay(900); shot("playlist") }
        part("mini") { if (Player.tune == null) { Player.play(songs); check("it plays") { Player.isPlaying } }; press(KeyEvent.VK_CONTROL, KeyEvent.VK_M); check("the mini player opens") { MiniWindow.isOpen }; delay(1200); shot("mini"); MiniWindow.isOpen = false; delay(300); window.toFront(); window.requestFocus() }
        part("back") { click("side-liked-songs"); click("playlist-Night drive"); press(KeyEvent.VK_ALT, KeyEvent.VK_LEFT); check("Alt and the arrow go back") { Library.music.lastOrNull() == MusicRoute.Liked }; click("side-home"); delay(700); shot("home again") }
        part("search") { click("side-search"); delay(800); shot("search") }
        part("typing") {
            Library.music = emptyList(); click("side-search"); click("music-field"); check("the field has the letters") { Keys.typing > 0 }
            val before = MusicStore.all.liked.size; val volume = Loud.level; val shuffled = Player.isShuffled; val again = Player.repeats
            type("lofi smooth rym q")
            check("what's typed is in the field") { nodes().any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "lofi smooth rym q" } }
            check("letters in a field are only letters") { MusicStore.all.liked.size == before && !Player.isOpen && SidePanel.kind == null && Loud.level == volume && Player.isShuffled == shuffled && Player.repeats == again }
            shot("typed"); press(KeyEvent.VK_ESCAPE); check("Esc leaves the field") { Keys.typing == 0 && Library.music.lastOrNull() == MusicRoute.Search }
            click("music-field"); check("back in the field") { Keys.typing > 0 }; click("side-liked-songs"); check("another page takes the keyboard along") { Keys.typing == 0 }
            press(KeyEvent.VK_M); check("M is a key again") { Loud.level != volume || Loud.isSilent }; press(KeyEvent.VK_M)
        }
        part("replay") { click("side-replay"); delay(1500); shot("replay") }
        part("files") { click("side-files"); find("Holiday.zip"); shot("files"); click("Photo.jpg"); delay(1500); shot("photo"); press(KeyEvent.VK_ALT, KeyEvent.VK_LEFT) }
        part("chosen") {
            // What can be done with chosen files stands above the player, and keys belong to what's open.
            if (Player.tune == null) { click("side-liked-songs"); click("tune-Harbour"); check("it plays") { Player.isPlaying } }
            click("side-files"); find("Holiday.zip"); click("More"); click("Select"); click("Holiday.zip"); delay(600); shot("chosen files")
            check("the buttons for chosen files are in sight") { val convert = see("Convert"); val bar = see("bar"); val side = see("side-files"); convert != null && bar != null && side != null && convert.bottom <= bar.top && convert.left >= side.right }
            press(KeyEvent.VK_ESCAPE); find("Photo.jpg"); click("Photo.jpg"); delay(1500)
            Player.pause(); delay(300); val at = Player.now; press(KeyEvent.VK_RIGHT); delay(600); check("an arrow turns pictures, not the song") { kotlin.math.abs(Player.now - at) < 1.0 }
            press(KeyEvent.VK_ALT, KeyEvent.VK_LEFT); delay(600)
            press(KeyEvent.VK_CONTROL, KeyEvent.VK_COMMA); delay(900); press(KeyEvent.VK_CONTROL, KeyEvent.VK_K); check("nothing opens behind the settings") { !Palette.isOpen }; press(KeyEvent.VK_ESCAPE); delay(600)
        }
        part("film") {
            if (Player.tune == null) { click("side-liked-songs"); click("tune-Harbour"); check("it plays") { Player.isPlaying } }; Player.pause()
            com.transformer.anyformat.core.Media.ffmpeg(listOf("-filter_complex", "testsrc2=s=1280x720:d=60:r=30[v];sine=d=60[a]", "-map", "[v]", "-map", "[a]", "-c:v", "mpeg4", "-pix_fmt", "yuv420p", File(com.transformer.anyformat.core.Paths.documents, "Clip.mp4").path))
            click("side-files"); find("Clip.mp4"); click("Clip.mp4"); delay(2500); point(Rect(700f, 400f, 720f, 420f)); shot("film")
            press(KeyEvent.VK_F); delay(1200); point(Rect(700f, 420f, 720f, 440f)); delay(500); shot("film on the whole screen")
            check("a film has the whole screen") { Desk.isFull && see("bar") == null && see("side-files") == null && see("Leave full screen") != null }
            press(KeyEvent.VK_ESCAPE); delay(1200); point(Rect(700f, 400f, 720f, 420f)); delay(500); shot("film in the window again")
            check("Escape makes it small again, with everything around it") { val turn = see("Full screen"); val bar = see("bar"); !Desk.isFull && turn != null && bar != null && turn.bottom <= bar.top }
            // With the mouse: moving it shows the buttons, a click stops and goes on, two clicks turn it.
            check("the buttons go away by themselves") { see("Full screen") == null }
            point(Rect(600f, 360f, 620f, 380f)); check("the mouse brings the buttons back") { see("Full screen") != null }
            suspend fun push() { robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); delay(30); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK) }
            val spot = Rect(420f, 250f, 440f, 270f); point(spot); push(); delay(500)
            check("a click stops the film") { nodes().any { it.isCalled("Film") && it.config.getOrNull(SemanticsProperties.StateDescription) == "Paused" } }
            push(); delay(500); check("another one goes on") { nodes().any { it.isCalled("Film") && it.config.getOrNull(SemanticsProperties.StateDescription) == "Playing" } }
            push(); delay(90); push(); delay(1200); check("two clicks make it big, and it still plays") { Desk.isFull && nodes().any { it.isCalled("Film") && it.config.getOrNull(SemanticsProperties.StateDescription) == "Playing" } }
            check("on the whole screen the buttons go away, too") { see("Leave full screen") == null }; shot("film alone")
            press(KeyEvent.VK_ESCAPE); delay(1000); check("small again, with its buttons") { !Desk.isFull && see("Full screen") != null }
            press(KeyEvent.VK_ALT, KeyEvent.VK_LEFT); delay(600)
        }
        part("tiny") {
            // The smallest window with the biggest letters that people with a laptop choose.
            if (Player.tune == null) { click("side-liked-songs"); click("tune-Harbour"); check("it plays") { Player.isPlaying } }; Player.pause()
            val old = window.size; window.setSize(720, 520); delay(900)
            for (n in 1..5) {
                press(KeyEvent.VK_CONTROL, KeyEvent.VK_EQUALS); delay(500)
                check("the buttons fit at ${(Keys.zoom * 100).toInt()} %") { val next = see("now-next"); val play = see("now-toggle"); val bar = see("bar"); next != null && play != null && bar != null && next.width > 30 * Keys.zoom && next.right < bar.right && play.right <= next.left + 1 }
                if (n == 2 || n == 5) shot("tiny $n")
                Player.isOpen = true; delay(1100); if (n == 2 || n == 5) shot("tiny player $n")
                check("and in the big player") { val toggle = nodes().filter { it.isCalled("now-toggle") }.map { it.boundsInWindow }.maxByOrNull { it.width }; val below = nodes().filter { it.isCalled("Mini player") }.map { it.boundsInWindow }.maxByOrNull { it.bottom }; toggle != null && below != null && below.bottom <= window.contentPane.height * scale + 1 && toggle.bottom <= below.top + 8 }
                Player.isOpen = false; delay(900)
                if (Keys.zoom >= 1.5f) break
            }
            press(KeyEvent.VK_CONTROL, KeyEvent.VK_0); window.size = old; delay(700)
        }
        part("settings") { press(KeyEvent.VK_CONTROL, KeyEvent.VK_COMMA); delay(1000); shot("settings"); point(find("settings"))
            // Slowly: where the screen is slow, the list still runs when the wheel has long stopped.
            fun whole() = see("widgets")?.let { row -> see("settings")?.let { list -> row.height > 40 * scale && row.bottom < list.bottom - 4 && row.top > list.top + 60 * scale } } == true
            for (n in 0 until 60) { if (whole()) { delay(700); if (whole()) break }; robot.mouseWheel(1); delay(250) }
            click("widgets"); check("the page about the PC opens") { see("Start with Windows") != null }; delay(500); shot("on this pc")
            press(KeyEvent.VK_ESCAPE); delay(400); if (see("settings") == null) { press(KeyEvent.VK_CONTROL, KeyEvent.VK_COMMA); find("settings") }; point(find("settings")); repeat(45) { robot.mouseWheel(4); delay(40) }; delay(1200); shot("the last settings") }
        part("shortcuts") { press(KeyEvent.VK_F1); delay(700); shot("keys") }
        part("pulling") {
            val focus = { MusicStore.all.playlists.first { it.name == "Focus" }.tunes.map { it.title } }
            click("side-liked-songs"); val had = focus().size
            carry("tune-Morning Light", find("playlist-Focus")) { shot("pulling a song") }; check("a song that's pulled onto a playlist is in it") { focus().size == had + 1 && focus().last() == "Morning Light" }
            if (Player.tune == null) { click("tune-Harbour"); check("it plays") { Player.isPlaying } }
            val length = Player.queue.size; carry("tune-Night Train", find("mini-player")); check("a song that's pulled onto the player comes next") { Player.queue.size >= length && Player.queue.getOrNull(Player.index + 1)?.tune?.title == "Night Train" }
            carry("tune-Night Train", Rect(420f, 40f, 460f, 60f)); check("nothing happens anywhere else") { SongDrag.tune == null && focus().size == had + 1 }
            press(KeyEvent.VK_Q); find("panel"); delay(600); val order = Player.queue.map { it.id }
            val rows = nodes().filter { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("queued-") == true }.map { it.boundsInWindow }.filter { it.height > 1 }.sortedBy { it.top }
            if (rows.size > 1) { pull(rows[1], rows[0], 0.4f, 0.4f, 0.2f) { shot("pulling in the queue") }; check("songs in the queue change places") { Player.queue.map { it.id } != order && Player.queue.size == order.size } } else notes += "too few songs in the queue: ${rows.size}"
            press(KeyEvent.VK_Q); gone("panel")
        }
        // Many people click twice on everything.
        part("clicks") {
            // The robot's own clicks come too late for a double click where the screen is slow. These are what Windows says about a quick one.
            suspend fun twice(name: String) {
                point(find(name)); val at = java.awt.MouseInfo.getPointerInfo().location; val inside = java.awt.Point(at).also { SwingUtilities.convertPointFromScreen(it, window) }
                val on = SwingUtilities.getDeepestComponentAt(window, inside.x, inside.y); SwingUtilities.convertPointFromScreen(at, on); val start = System.currentTimeMillis()
                for (n in 0..1) for ((kind, held) in listOf(MouseEvent.MOUSE_PRESSED to InputEvent.BUTTON1_DOWN_MASK, MouseEvent.MOUSE_RELEASED to 0))
                    java.awt.EventQueue.invokeLater { on.dispatchEvent(MouseEvent(on, kind, start + n * 120L + if (held == 0) 50 else 0, held, at.x, at.y, n + 1, false, MouseEvent.BUTTON1)) }
                delay(1400)
            }
            click("side-liked-songs"); val other = listOf("Harbour", "Morning Light").first { it != Player.tune?.title }
            twice("tune-$other"); check("two clicks on a song play it") { Player.tune?.title == other && Player.isPlaying }
            Player.play(songs); delay(700); press(KeyEvent.VK_Q); find("panel"); delay(700); val next = Player.queue.getOrNull(Player.index + 1)?.tune?.title
            twice("queued-$next"); check("two clicks in the queue jump once") { Player.tune?.title == next && Player.isPlaying }; press(KeyEvent.VK_Q); gone("panel")
            twice("mini-player"); check("two clicks open the player") { Player.isOpen && Player.isPlaying }; press(KeyEvent.VK_ESCAPE)
            twice("side-settings"); check("two clicks open the settings, and leave them open") { Settings.isOpen }; press(KeyEvent.VK_ESCAPE); check("they close") { !Settings.isOpen }
            Player.play(songs + songs); delay(700); twice("now-next"); check("two clicks on “next” are two songs") { Player.index == 2 }
        }
        part("picking") {
            val focus = { MusicStore.all.playlists.first { it.name == "Focus" }.tunes.size }; val picked = { SongPicking.now?.picked?.size ?: -1 }
            suspend fun with(key: Int, what: suspend () -> Unit) { robot.keyPress(key); delay(60); try { what() } finally { robot.keyRelease(key) }; delay(150) }
            click("side-liked-songs"); find("tune-Harbour"); val before = Player.tune?.id; val had = focus()
            val names = nodes().mapNotNull { node -> node.config.getOrNull(SemanticsProperties.TestTag)?.takeIf { it.startsWith("tune-") }?.let { it.removePrefix("tune-") to node.boundsInWindow } }.filter { it.second.height > 1 }.distinctBy { it.first }.sortedBy { it.second.top }.map { it.first }
            with(KeyEvent.VK_CONTROL) { click("tune-" + names[0]) }; check("Ctrl and a click pick a song, and don't play it") { picked() == 1 && Player.tune?.id == before }
            with(KeyEvent.VK_SHIFT) { click("pick-" + names[2]) }; check("Shift and a click pick everything up to there") { picked() == 3 }
            find("picked"); delay(400); shot("picking")
            click("pick-" + names[1]); check("a click takes one of them out") { picked() == 2 }
            click("pick-" + names[0], InputEvent.BUTTON3_DOWN_MASK); check("the right button has a menu for all of them") { Sheets.menus > 0 }; shot("menu for several"); press(KeyEvent.VK_ESCAPE); check("Esc closes the menu") { Sheets.wants == 0 }
            press(KeyEvent.VK_CONTROL, KeyEvent.VK_A); check("Ctrl and A pick all") { picked() == 3 }
            carry("pick-" + names[1], find("playlist-Focus")) { shot("pulling several") }; check("all of them land in the playlist") { focus() == 3 && SongPicking.now?.isOn == false }
            if (had == 3) notes += "they were there before"
            with(KeyEvent.VK_CONTROL) { click("tune-" + names[2]) }; press(KeyEvent.VK_ESCAPE); check("Esc ends it") { SongPicking.now?.isOn == false && Library.music.lastOrNull() == MusicRoute.Liked }
            with(KeyEvent.VK_CONTROL) { click("tune-" + names[1]); click("pick-" + names[2]) }; press(KeyEvent.VK_ENTER); check("Enter plays what's picked") { Player.queue.count { !it.automatic } == 2 && Player.tune?.title == names[1] && Player.isPlaying }
            click("playlist-Focus"); find("tune-" + names[0]); press(KeyEvent.VK_CONTROL, KeyEvent.VK_A); press(KeyEvent.VK_DELETE); check("Del empties the playlist") { focus() == 0 }
        }
        // Windows itself moves the window and makes it big. It measures in the dots of the screen, and those are smaller than the app's when everything is shown larger.
        if (Shell.isThere) part("titlebar") {
            val big = { window.extendedState and java.awt.Frame.MAXIMIZED_BOTH == java.awt.Frame.MAXIMIZED_BOTH }; val old = window.bounds
            click("Maximize"); check("the button makes the window big") { big() }; delay(900); shot("whole screen")
            click("Restore"); check("and small again") { !big() && window.size == old.size }
            // Somebody in a hurry, somebody who thinks it over while Windows shows its layouts, and everything in between. Java looks every 200 ms where the mouse is, and once that swallowed clicks here.
            var lost = 0; val waits = listOf(20, 60, 100, 140, 180, 220, 300, 450, 900, 1400)
            for ((n, wait) in waits.withIndex()) for (held in listOf(40, 130)) {
                val was = big(); rest(); point(find(if (was) "Restore" else "Maximize")); delay(wait.toLong())
                robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); delay(held.toLong()); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
                for (i in 1..25) { if (big() != was) break; delay(100) }; if (big() == was) { lost++; if (lost == 1) shot("lost click $n") }; delay(250)
            }
            notes += "the button that makes it big: $lost of ${waits.size * 2} clicks lost"; check("every click on it counts") { lost == 0 }
            if (big()) { click("Restore"); check("small once more") { !big() } }
            // Pressed, but let go somewhere else: nothing happens.
            point(find("Maximize")); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); delay(80); point(Rect(0f, 200f, window.width.toFloat(), 210f)); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); delay(700); check("let go elsewhere, and nothing happens") { !big() }
            rest(); window.bounds = old; delay(400)
            suspend fun pull(x: Int, y: Int) {
                // In the middle of the bar: its upper edge makes the window higher.
                scale.toFloat().let { point(Rect(0f, 14 * it, window.width * it, 20 * it), 0.55f) }; delay(400); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); val from = java.awt.MouseInfo.getPointerInfo().location
                for (n in 1..12) { robot.mouseMove(from.x + x * n / 12, from.y + y * n / 12); delay(25) }
                delay(200); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); delay(700)
            }
            val before = window.location; pull(-40, 30); val now = window.location; notes += "pulled by -40, 30: moved by ${now.x - before.x}, ${now.y - before.y}, scale $scale"
            check("the title bar takes the window along") { kotlin.math.abs(now.x - before.x + 40) < 12 && kotlin.math.abs(now.y - before.y - 30) < 12 }
            pull(40, -30); window.bounds = old; delay(500)
        }
        part("low") {
            // A laptop: its playlists are still in sight, and the three at the bottom stand side by side.
            val old = window.size; window.setSize(1280, 672); delay(1200); rest(); shot("low window")
            val files = find("side-files"); val list = see("playlist-Night drive")
            check("a laptop shows the playlists") { list != null && list.bottom < files.top }
            click("playlist-Night drive"); check("the playlist opens") { Library.music.lastOrNull() is MusicRoute.Playlist }
            click("side-files"); check("the files open") { Library.tab == Library.Tab.files }; click("side-home"); window.size = old; delay(600)
        }
        part("narrow") { val old = window.size; click("side-home"); window.setSize(860, 640); delay(1200); rest(); shot("small window"); window.size = old; delay(600) }
        CardState.side = CardState.Side.cover
        part("mistakes") {
            // A page that can't be drawn: once it took the whole app along. The first time only what lay over the page goes away, the second time the page too.
            click("side-liked-songs"); if (Player.tune == null) click("tune-Harbour") else Player.resume(); check("it plays") { Player.isPlaying }
            for (times in 1..2) {
                val old = Mend.turn; Mend.trials = 1
                check("there's a new window") { Mend.turn > old && Frame.window != null && Frame.window !== window }
                delay(2500); (Frame.window as? ComposeWindow)?.let { window = it }
                check("a mistake doesn't stop the music") { Player.isPlaying }
                check("the page is ${if (times == 1) "still there" else "gone"}") { Library.music.isEmpty() == (times == 2) }
            }
            // And the new window hears everything.
            press(KeyEvent.VK_CONTROL, KeyEvent.VK_K); find("palette"); press(KeyEvent.VK_ESCAPE)
            shot("after a mistake"); click("side-home"); find("front"); shot("home after a mistake")
        }
    }
}

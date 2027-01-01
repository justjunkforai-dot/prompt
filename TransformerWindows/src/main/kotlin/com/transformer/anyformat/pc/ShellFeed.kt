package com.transformer.anyformat.pc

import android.net.Uri
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toAwtImage
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Transfer
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.ui.Awake
import com.transformer.anyformat.ui.Comings
import com.transformer.anyformat.ui.Covers
import com.transformer.anyformat.ui.Doors
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.MusicRoute
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import com.transformer.anyformat.ui.Frame as Edge

/** Between the app and Windows: what plays and what's being worked on goes out, what somebody presses on the taskbar or the keyboard comes in. Main thread only. */
internal object ShellFeed {
    var window: java.awt.Frame? = null; private set
    val shell: ShellWindow? get() = window?.let(ShellWindow::of)
    private var leave: () -> Unit = {}

    fun begin(window: java.awt.Frame, leave: () -> Unit) {
        this.window = window; this.leave = leave
        // After a mistake there's a new window, and nobody has to follow the old one any more.
        following.forEach { it.cancel() }; following.clear()
        // First of all: nobody should see two title bars, not even for a moment.
        val shell = ShellWindow.of(window).apply { bar.tell() }
        if (window.iconImages.isEmpty() && icons.isNotEmpty()) window.iconImages = icons
        shell.dress()
        Edge.window = window; Edge.close = ::close; Edge.grab = shell::grab
        follow({ shell.isMaximized }) { Edge.isBig = it }
        follow({ shell.isActive }) { on -> Edge.isFront = on; if (on) { lookedAt(); App.scope.launch { Comings.back() } } }
        follow({ Desk.isFull }) { shell.fill(it) }
        // Work needs the PC, but only films, lyrics and the like need its screen.
        follow({ Awake.isOn to (Awake.isOn && (Library.jobs.isEmpty() || Desk.isFull || Player.isOpen && Player.isPlaying)) }) { (work, screen) -> Shell.awake(screen, work) }
        window.addWindowStateListener { if (it.newState and java.awt.Frame.ICONIFIED != 0) Comings.gone() }
        listenToMouse(window)
        Shell.onWish = ::take
        Shell.onQuit = ::quit
        ShellMedia.onWish = ::press
        ShellTaskbar.onTray = ::appear
        ShellTaskbar.onNote = { _, link -> appear(); go(link) }
        if (Shell.isPreparing) { shell.vanish(); if (!window.isVisible) window.isVisible = true } else if (!window.isVisible) wait()
        tell()
    }
    private val following = ArrayList<Job>()
    private fun <T> follow(read: () -> T, tell: (T) -> Unit) { following += App.scope.launch { snapshotFlow(read).collect { tell(it) } } }
    /** The app's own icon. It lies next to the app, and in the project while the app is being made. */
    val icon: File? by lazy { listOfNotNull(System.getProperty("compose.application.resources.dir")?.let { File(it, "icon.png") }, File("packaging/icon.png")).firstOrNull { it.isFile }?.absoluteFile }
    private val picture: BufferedImage? by lazy { icon?.let { runCatching { ImageIO.read(it) }.getOrNull() } }
    private val icons: List<BufferedImage> by lazy { picture?.let { all -> listOf(16, 20, 24, 32, 40, 48, 64, 128, 256).map { ShellIcons.fit(all, it) } }.orEmpty() }
    /** Reading and shrinking it takes a tenth of a second, and the first picture of the window would have to wait for it. */
    fun readAhead() = Thread({ runCatching { icons } }, "icon").apply { isDaemon = true }.start()

    // MARK: Coming and going

    /** Out of the taskbar, from behind other windows, or from next to the clock. */
    fun appear() {
        val window = window ?: return
        if (!window.isVisible) window.isVisible = true
        if (window.extendedState and java.awt.Frame.ICONIFIED != 0) window.extendedState = window.extendedState and java.awt.Frame.ICONIFIED.inv()
        window.toFront(); shell?.toFront()
        ShellTaskbar.trayAway(); isWaiting = false
    }
    /** The cross in the corner. As long as music plays or something is being made, the app goes on next to the clock. Otherwise it ends. */
    fun close() {
        if (!Shell.isThere || Library.jobs.isEmpty() && !(Player.isPlaying && Prefs.bool("stays", true))) return quit()
        if (!wait()) { shell?.minimize(); return }
        window?.isVisible = false; Comings.gone()
        if (Prefs.bool("told-clock")) return
        Prefs.set("told-clock", true)
        Desk.note("Transformer is still here", if (Library.jobs.isEmpty()) "Your music plays on. You'll find the app next to the clock." else "It finishes what it's doing. You'll find the app next to the clock.", "")
    }
    fun quit() { com.transformer.anyformat.music.ForYou.saveNow(); Comings.gone(); ShellTaskbar.trayAway(); ShellMedia.gone(); leave() }

    private var isWaiting = false
    /** An icon next to the clock, only while there's no window. */
    private fun wait(): Boolean {
        isWaiting = ShellTaskbar.tray(picture ?: ShellIcons.tile(Symbol.Music, 32), "Transformer")
        if (isWaiting) offer()
        return isWaiting
    }
    private fun offer() {
        val tune = Player.tune
        val music = if (tune == null) emptyList() else listOf(ShellTaskbar.Entry(if (Player.isPlaying) "Pause" else "Play") { press(if (Player.isPlaying) ShellMedia.Wish.Pause else ShellMedia.Wish.Play) }, ShellTaskbar.Entry("Next song") { press(ShellMedia.Wish.Next) }, ShellTaskbar.Entry("Previous song") { press(ShellMedia.Wish.Previous) }, ShellTaskbar.Entry.Line)
        ShellTaskbar.trayMenu(listOf(ShellTaskbar.Entry("Open Transformer", isMain = true, click = ::appear), ShellTaskbar.Entry.Line) + music + ShellTaskbar.Entry("Quit", click = ::quit))
    }

    // MARK: Files and links from outside

    private fun take(wish: Shell.Wish) {
        if (wish.isHidden && wish.files.isEmpty() && wish.links.isEmpty()) return
        appear()
        wish.links.lastOrNull()?.let(::go)
        val files = wish.files.ifEmpty { return }
        // The big player would hide where it goes.
        Player.isOpen = false
        when {
            // Where the file is: what's made of it lands next to it.
            wish.converts -> { Library.tab = Library.Tab.files; Library.path = listOfNotNull(files[0].parentFile); Library.converting = files.filter { it.isFile }.ifEmpty { null } }
            files.size == 1 && Transfer.isExport(files[0].name) -> { Library.tab = Library.Tab.music; Library.music = listOf(MusicRoute.Transfer); App.scope.launch { Transfer.read(files.map(Uri::fromFile)) } }
            files.size == 1 -> Library.open(files[0])
            else -> { Library.tab = Library.Tab.files; Library.add(files.map(Uri::fromFile)) }
        }
    }
    /** "transformer:search", or a website, whose video or song can be downloaded. */
    private fun go(link: String) { if (link.startsWith("transformer:", ignoreCase = true)) Doors.open(link.drop(12).trimStart('/')) else if (link.startsWith("http", ignoreCase = true)) Doors.open(Doors.Way.Download(link)) }

    // MARK: Music

    private fun press(wish: ShellMedia.Wish) {
        when (wish) {
            ShellMedia.Wish.Play -> Player.resume()
            ShellMedia.Wish.Pause, ShellMedia.Wish.Stop -> Player.stopForGood()
            ShellMedia.Wish.Next -> Player.next()
            ShellMedia.Wish.Previous -> Player.previous()
            ShellMedia.Wish.Forward -> jump(10.0)
            ShellMedia.Wish.Back -> jump(-10.0)
            is ShellMedia.Wish.Seek -> if (!Player.isLive) Player.seek(wish.to.coerceAtLeast(0.0))
            is ShellMedia.Wish.Shuffle -> if (wish.on != Player.isShuffled) Player.toggleShuffle()
            is ShellMedia.Wish.Again -> Player.repeats = when (wish.how) { ShellMedia.Repeat.No -> Player.Repeat.off; ShellMedia.Repeat.Song -> Player.Repeat.one; ShellMedia.Repeat.All -> Player.Repeat.all }
            is ShellMedia.Wish.Speed -> Player.speed = wish.to.toFloat().coerceIn(0.5f, 2f)
        }
        tell()
    }
    private fun jump(by: Double) { if (!Player.isLive) Player.seek((Player.now + by).coerceIn(0.0, maxOf(0.0, Player.clock.length - 1))) }

    private var isTelling = false
    /** Called for every little thing; several of them become one. */
    fun tell() { if (window == null || !Shell.isThere || isTelling) return; isTelling = true; SwingUtilities.invokeLater { isTelling = false; now() } }

    private data class Face(val id: String, val title: String, val artist: String, val album: String, val art: String?, val hasNext: Boolean)
    private var shown: Face? = null
    private var painting: Job? = null
    private var counting: Job? = null
    private var cover: Pair<String, ByteArray>? = null
    private fun now() {
        val tune = Player.tune
        if (tune == null) { if (shown != null) { shown = null; painting?.cancel(); ShellMedia.gone(); shell?.thumbs(emptyList()) }; if (isWaiting) offer(); return }
        val face = Face(tune.id, tune.title, tune.artist.orEmpty(), tune.album.orEmpty(), tune.art, Player.index < Player.queue.lastIndex || Player.repeats != Player.Repeat.off)
        if (face != shown) {
            shown = face; painting?.cancel()
            val name = Covers.name(tune)
            fun song() = ShellMedia.song(face.title, face.artist, face.album, cover?.takeIf { it.first == name }?.second, true, face.hasNext)
            song()
            if (cover?.first != name) painting = App.scope.launch {
                val made = Covers.load(tune, 560) ?: return@launch
                cover = name to (withContext(Dispatchers.Default) { jpeg(made) } ?: return@launch)
                song(); count()
            }
            remember()
        }
        count()
        val plays = Player.isPlaying; val liked = MusicStore.likes(tune)
        shell?.thumbs(listOfNotNull(
            ShellWindow.Thumb(Symbol.Previous, "Previous song") { press(ShellMedia.Wish.Previous) },
            ShellWindow.Thumb(if (plays) Symbol.Pause else Symbol.Play, if (plays) "Pause" else "Play") { press(if (Player.isPlaying) ShellMedia.Wish.Pause else ShellMedia.Wish.Play) },
            ShellWindow.Thumb(Symbol.Next, "Next song", face.hasNext) { press(ShellMedia.Wish.Next) },
            if (tune.isLive) null else ShellWindow.Thumb(if (liked) Symbol.Liked else Symbol.Like, if (liked) "Liked" else "Like") { Player.tune?.let(MusicStore::toggleLike); tell() },
        ))
        if (isWaiting) offer()
        if (plays && counting?.isActive != true) counting = App.scope.launch { while (Player.isPlaying) { count(); delay(1000) } }
    }
    private fun count() = ShellMedia.state(Player.isPlaying, Player.now, if (Player.isLive) 0.0 else Player.clock.length, Player.speed.toDouble(), Player.isShuffled, when (Player.repeats) { Player.Repeat.off -> ShellMedia.Repeat.No; Player.Repeat.one -> ShellMedia.Repeat.Song; Player.Repeat.all -> ShellMedia.Repeat.All })
    private fun jpeg(picture: ImageBitmap): ByteArray? = runCatching { Image.makeFromBitmap(picture.asSkiaBitmap()).use { it.encodeToData(EncodedImageFormat.JPEG, 90)?.bytes } }.getOrNull()

    private var listing: Job? = null
    private var listed: List<String>? = null
    /** The list on a right click on the taskbar button. Windows writes it down, so it isn't bothered with every song at once. */
    private fun remember() {
        listing?.cancel()
        listing = App.scope.launch {
            delay(4000)
            // The address ends up on a command line: only plain ones get there.
            val recent = MusicStore.all.recent.mapNotNull { tune -> tune.page?.takeIf { Regex("https://[\\w\\-./?=&%+~:]+").matches(it) }?.let { tune to it } }.take(5)
            if (recent.map { it.second } == listed) return@launch
            listed = recent.map { it.second }
            ShellTaskbar.list(
                listOf(ShellTaskbar.Door("Search for music", "transformer:search", Symbol.Search), ShellTaskbar.Door("Play your mix", "transformer:mix", Symbol.Play), ShellTaskbar.Door("Play liked songs", "transformer:liked", Symbol.Liked), ShellTaskbar.Door("Paste a link", "transformer:paste", Symbol.Paste)),
                "Lately", recent.map { (tune, page) -> ShellTaskbar.Door(tune.title, "transformer:listen:$page", Symbol.Music, small(tune), tune.artist.orEmpty()) },
            )
        }
    }
    private suspend fun small(tune: Tune): BufferedImage? = runCatching { Covers.load(tune, 160)?.toAwtImage() }.getOrNull()

    // MARK: Work

    private var working: Job? = null
    private var failed = false
    fun works() {
        if (window == null || !Shell.isThere || working?.isActive == true) return
        working = App.scope.launch {
            val before = Library.failure; val began = System.nanoTime()
            var last: Library.Job? = null
            while (Library.jobs.isNotEmpty()) {
                Library.active.firstOrNull()?.let { last = it; shell?.progress(if (it.progress <= 0) ShellWindow.Progress.Busy else ShellWindow.Progress.Works, it.progress) }
                delay(400)
            }
            val away = shell?.isInFront == false; val problem = Library.failure?.takeIf { it != before }
            failed = away && problem != null
            if (failed) shell?.progress(ShellWindow.Progress.Failed, 1.0) else shell?.progress(ShellWindow.Progress.None)
            // Whoever has waited longer than a moment and does something else by now wants to know.
            if (!away || System.nanoTime() - began < 8_000_000_000) return@launch
            shell?.attention()
            val name = Library.result?.name ?: last?.name.orEmpty()
            Desk.note(if (problem != null) "That didn't work" else "Ready", when { last?.isPrivate == true -> "It's about a private file."; problem != null -> problem.lineSequence().first(); else -> name.ifEmpty { last?.title.orEmpty() } }, "transformer:files")
        }
    }
    private fun lookedAt() { if (failed) { failed = false; shell?.progress(ShellWindow.Progress.None) } }

    // MARK: The mouse

    private var ear: java.awt.event.AWTEventListener? = null
    private fun listenToMouse(window: java.awt.Frame) = Toolkit.getDefaultToolkit().run { ear?.let(::removeAWTEventListener); addAWTEventListener(mouseOf(window).also { ear = it }, AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.MOUSE_EVENT_MASK) }
    private fun mouseOf(window: java.awt.Frame) = java.awt.event.AWTEventListener { e ->
        if (e is MouseEvent && (e.id == MouseEvent.MOUSE_MOVED || e.id == MouseEvent.MOUSE_DRAGGED || e.id == MouseEvent.MOUSE_EXITED) && e.component != null && (e.component === window || SwingUtilities.getWindowAncestor(e.component) === window)) {
            val at = if (e.component === window) e.point else SwingUtilities.convertPoint(e.component, e.point, window)
            Mouse.place = if (e.id == MouseEvent.MOUSE_EXITED || window.width <= 0 || window.height <= 0) 0f to 0f else (at.x * 2f / window.width - 1).coerceIn(-1f, 1f) to (at.y * 2f / window.height - 1).coerceIn(-1f, 1f)
        }
    }
}

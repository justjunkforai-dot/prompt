package com.transformer.anyformat.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import javax.swing.Timer

/**
 * The app as a part of Windows: one app at a time, what it's opened with, Explorer's menu, and what the PC is up to. The others are in the files next to this one:
 * [ShellWindow] and [ShellBar], [ShellMedia], [ShellTaskbar], [ShellFiles], [ShellSound], [ShellVault], [ShellRead]. On other systems all of it is harmless and does nothing.
 */
object Shell {
    /** Under this name Windows knows the app: in the taskbar, for notifications, next to the volume. The installer writes the same one. */
    const val ID = "Transformer.AnyFormat"
    val isThere: Boolean get() = ShellNative.isThere
    /** 17763 is Windows 10 1809, 22000 the first Windows 11. */
    val build: Int by lazy { ShellNative.ask(0) { windowsBuild() } }
    val isEleven: Boolean get() = build >= 22000

    /** What somebody wants from the app: files to open or to convert, links like "transformer:search" or of websites. Without any of them, it should just show itself. */
    class Wish(val files: List<File>, val links: List<String>, /** From "Convert with Transformer". */ val converts: Boolean, /** Windows has started it by itself: no window. */ val isHidden: Boolean)
    /** Is told what the app was started with, and everything that a second start hands over. What comes before anybody listens waits. */
    var onWish: ((Wish) -> Unit)? = null
        set(value) { field = value; if (value != null) SwingUtilities.invokeLater(::deliver) }
    /** The installer or Windows asks the app to end, and waits for it. */
    var onQuit: (() -> Unit)? = null
    /** Drives came or went. */
    var onDrives: (() -> Unit)? = null

    /**
     * The first thing in main(). False: another one runs already, has got the arguments, and this one should simply end.
     * Has to come before the first window, or the taskbar takes it for just another Java program.
     */
    fun first(arguments: Array<String>): Boolean {
        if (isNoting) {
            System.setProperty("transformer.home", notebook.path); System.setProperty("compose.aot.training-run", "true")
            later("enough", 180_000) { System.exit(0) }
        } else if ("--prepare" in arguments) { runCatching { takeNotes(true)?.waitFor(20, TimeUnit.SECONDS) }; return false }
        val alone = !isPreparing && "--walk" !in arguments && "--alone" !in arguments
        ShellNative.ask(Unit) { identity(ID.raw) }
        val full = arguments.map { a -> if (a.startsWith("-") || ':' in a.drop(2).take(12)) a else File(a).let { if (it.exists()) it.absolutePath else a } }
        if (!ShellNative.ask(true) { first(full.raw, alone) }) return false
        ShellNative.listen { e ->
            when (e.kind) {
                ShellNative.ARGUMENTS -> hear(e.text.split('\u0000').filter { it.isNotEmpty() })
                ShellNative.QUIT, ShellNative.SESSION_END -> onQuit?.invoke()
                ShellNative.SETTINGS, ShellNative.SCREENS -> { looks = readLooks(); ShellWindow.lookAgain() }
                ShellNative.POWER -> power = readPower()
                ShellNative.DRIVES -> onDrives?.invoke()
            }
        }
        if (isThere) SwingUtilities.invokeLater { looks = readLooks(); power = readPower() }
        SwingUtilities.invokeLater { hear(full) }
        if (alone && isThere) later("notes", 60_000) { takeNotes(false) }
        return true
    }

    /** The app runs once so that Java can note down what it loads, see [takeNotes]. Nobody sees that one, and it ends by itself. */
    val isPreparing: Boolean get() = isNoting || System.getProperty("compose.aot.training-run") == "true"
    private val isNoting = System.getenv("TRANSFORMER_NOTES") != null
    private val notebook = File(System.getProperty("java.io.tmpdir"), "TransformerNotes")
    /**
     * With notes about what the app loads (app.jsa) Java starts about twice as fast. But they are only good for the folder they were made in and for exactly these parts of the app,
     * and Java never replaces ones that don't fit. So the app has them made where it is: the installer asks for it with "--prepare", and an app that was only unpacked or moved finds out by itself.
     * Noting takes a lot of time, so a second app does it, without a window that anybody sees and with a data folder that is thrown away.
     */
    private fun takeNotes(isSure: Boolean): Process? {
        val program = System.getProperty("jpackage.app-path")?.let(::File)?.takeIf { isThere && it.isFile } ?: return null
        val notes = File(program.parentFile, "app/app.jsa"); val about = File(notes.path + ".txt"); val parts = System.getProperty("java.class.path")
        val now = parts + "\n" + (parts.split(File.pathSeparator).maxOfOrNull { File(it).lastModified() } ?: 0)
        if (!isSure && about.isFile && about.readText() == now) { if (notes.isFile) notebook.deleteRecursively(); return null }
        // Where nothing can be written, it ends here and everything stays as it is.
        about.writeText(now); notes.delete(); notebook.deleteRecursively()
        val asks = ProcessBuilder(program.path, "--hidden").redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
        asks.environment().let { it["TRANSFORMER_NOTES"] = "1"; it["_JAVA_OPTIONS"] = "${it["_JAVA_OPTIONS"].orEmpty()} -XX:+AutoCreateSharedArchive".trim() }
        return asks.start().also { it.onExit().thenRun { notebook.deleteRecursively() } }
    }
    private fun later(name: String, millis: Long, work: () -> Unit) = Thread({ Thread.sleep(millis); runCatching(work) }, name).apply { isDaemon = true }.start()

    // Explorer starts a program for every single file, so files that come shortly after each other belong together.
    private val waiting = ArrayList<String>()
    private var asked = false
    private val pause = Timer(250) { deliver() }.apply { isRepeats = false }
    internal fun hear(words: List<String>) {
        waiting += words; asked = true
        if (words.any { !it.startsWith("-") && File(it).exists() }) pause.restart() else if (!pause.isRunning) deliver()
    }
    private fun deliver() {
        val listener = onWish ?: return
        if (!asked || pause.isRunning) return
        val wish = read(waiting); waiting.clear(); asked = false
        listener(wish)
    }
    /** What a command line means. Only links that the app knows get through; everything else that isn't a file is ignored. */
    internal fun read(words: List<String>): Wish {
        val rest = words.filterIndexed { i, w -> !w.startsWith("--") && words.getOrNull(i - 1) != "--walk" }
        val links = rest.filter { w -> listOf("transformer:", "https://", "http://").any { w.startsWith(it, ignoreCase = true) } }
        return Wish((rest - links.toSet()).map(::File).filter { it.exists() }.distinct(), links, "--convert" in words, "--hidden" in words)
    }

    /** How Windows looks and behaves, as chosen in its settings. */
    data class Looks(val moves: Boolean = true, val seesThrough: Boolean = true, val isDark: Boolean = true, val hasDarkTaskbar: Boolean = true, val hasHighContrast: Boolean = false, /** 0xRRGGBB */ val accent: Int = 0x0078D4, /** Size of letters, 1 to 2.25. */ val letters: Float = 1f)
    /** Changes by itself; Compose draws anew. */
    var looks by mutableStateOf(Looks()); private set
    private fun readLooks(): Looks {
        val all = ShellNative.ask(-1L) { looks() }
        if (all < 0) return Looks()
        val on = { n: Int -> (all shr n) and 1L == 1L }
        return Looks(on(0), on(1), on(2), on(3), on(4), ((all shr 8) and 0xFFFFFF).toInt(), (((all shr 32) and 0xFFF) / 100f).coerceIn(1f, 2.25f))
    }

    /** [level] from 0 to 1, or nothing when there's no battery. */
    data class Power(val isOnBattery: Boolean = false, val isSaving: Boolean = false, val level: Float? = null)
    var power by mutableStateOf(Power()); private set
    private fun readPower(): Power = ShellNative.ask(-1L) { power() }.let { all -> if (all < 0) Power() else Power(all and 1L == 1L, all and 2L == 2L, (all shr 2).toInt().takeIf { it <= 100 }?.div(100f)) }

    enum class Screen { Free, /** A film or a presentation fills it. */ Film, Game }
    /** Whether something else fills the screen. Notifications should wait then, and pictures that move can rest. */
    val screen: Screen get() = Screen.entries[ShellNative.ask(0) { busyScreen() }.coerceIn(0, 2)]
    /** While [screen] the screen stays on, while [work] at least the PC does. Whoever turns it on turns it off again. */
    fun awake(screen: Boolean, work: Boolean = screen) = ShellNative.ask(Unit) { awake(screen, work) }

    // Explorer. All of this is written for this user only, and uninstalling takes it away again.

    /** "Convert with Transformer" on a right click. On Windows 11 it's under "Show more options": the first menu is only for apps with a paid signature. */
    var isInExplorer: Boolean
        get() = ShellNative.ask(false) { hasExplorerMenu() }
        set(value) = ShellNative.ask(Unit) { explorerMenu(value, "Convert with Transformer".raw) }
    /** Shows the app under "Open with" for these endings, without a dot, and lists it in Windows' settings for default apps. The user decides there: Windows lets no app decide it. */
    fun opens(endings: Collection<String>?) = ShellNative.ask(Unit) { openWith(endings != null, endings.orEmpty().filter { e -> e.isNotEmpty() && e.all { it.isLetterOrDigit() } }.raw) }
    /** Where one chooses which app opens what. */
    fun chooseDefaults() = ShellFiles.browse(if (isEleven) "ms-settings:defaultapps?registeredAppUser=Transformer" else "ms-settings:defaultapps")
    /** Off, until somebody wants it. Starts without a window. */
    var startsWithWindows: Boolean
        get() = ShellNative.ask(false) { startsWithWindows() }
        set(value) = ShellNative.ask(Unit) { startWithWindows(value) }
    /** Name and picture for notifications and links like "transformer:search", for the app that runs without the installer. */
    fun introduce(picture: File) = ShellNative.ask(Unit) { registerIdentity(ID.raw, picture.path.raw) }

    /** Pictures for the taskbar and notifications. They have to be files, because other programs show them. */
    internal val cache: File get() = File(Places.own, "shell").apply { mkdirs() }
}

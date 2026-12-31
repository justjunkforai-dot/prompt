package com.transformer.anyformat.pc

import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.Executors

/** What Windows shows outside of the window: the list on the taskbar button, the icon next to the clock, notifications. The button itself belongs to a window, see [ShellWindow]. Main thread only. */
object ShellTaskbar {
    // MARK: The list on a right click on the taskbar button

    /** [link] is what the app is started with, "transformer:search" for example. */
    class Door(val title: String, val link: String, val symbol: Symbol = Symbol.Music, val cover: BufferedImage? = null, val about: String = "")
    /** One after the other, away from the main thread: Windows writes files for it. */
    private val slowly = Executors.newSingleThreadExecutor { Thread(it, "taskbar").apply { isDaemon = true } }
    /** [tasks] are always there, [recent] stands under [title]. What people throw out of the list stays out for a while; Windows sees to that. */
    fun list(tasks: List<Door>, title: String = "", recent: List<Door> = emptyList()) {
        if (!Shell.isThere) return
        slowly.execute {
            runCatching {
                fun rows(all: List<Door>) = all.flatMap { d ->
                    val icon = if (d.cover != null) ShellIcons.file("cover-" + d.link.hashCode().toUInt().toString(16)) { ShellIcons.cover(d.cover, it) } else ShellIcons.file("door-" + d.symbol.name.lowercase()) { ShellIcons.tile(d.symbol, it) }
                    listOf(d.title, d.link, icon.path, d.about)
                }.raw
                val low = rows(recent)
                ShellNative.ask(false) { jumpList(Shell.ID.raw, rows(tasks), title.raw, low) }
                // Covers of songs that aren't in it any more.
                val used = recent.map { "cover-" + it.link.hashCode().toUInt().toString(16) + ".ico" }.toSet()
                Shell.cache.listFiles { f -> f.name.startsWith("cover-") && f.name !in used && System.currentTimeMillis() - f.lastModified() > 86_400_000 }?.forEach { it.delete() }
            }
        }
    }

    // MARK: Next to the clock

    class Entry(val title: String, val isOn: Boolean = false, val isEnabled: Boolean = true, val isMain: Boolean = false, val click: () -> Unit) { internal val isLine get() = title.isEmpty(); companion object { val Line = Entry("") {} } }
    private var entries = emptyList<Entry>()
    /** A click on it. */
    var onTray: (() -> Unit)? = null
    /** [picture] should be about 32 dots wide. Windows hides new icons behind the little arrow until somebody pulls them out. */
    fun tray(picture: BufferedImage, tip: String): Boolean = ShellNative.ask(false) { val size = ShellIcons.small.coerceAtLeast(16); trayShow(ShellIcons.fit(picture, size).dots(), size, tip.raw) }
    fun trayMenu(all: List<Entry>) { entries = all; ShellNative.ask(Unit) { trayMenu(all.map { it.title }.raw, IntArray(all.size) { i -> all[i].run { (if (isLine) 1 else 0) or (if (isOn) 2 else 0) or (if (isEnabled) 0 else 4) or (if (isMain) 8 else 0) } }) } }
    fun trayAway() = ShellNative.ask(Unit) { trayHide() }

    // MARK: Notifications

    /** Somebody clicked one: which one, and where it wants to go (its own link or that of a button). */
    var onNote: ((tag: String, link: String) -> Unit)? = null
    /**
     * Shows a notification. One with the same [tag] takes the place of the last. [picture] lies next to the text; it has to stay on the disk for a while.
     * False: Windows or the user doesn't want any from this app.
     */
    fun note(tag: String, title: String, text: String, link: String = "", picture: File? = null, buttons: List<Pair<String, String>> = emptyList(), isSilent: Boolean = false): Boolean =
        ShellNative.ask(false) { toast(Shell.ID.raw, tag.replace('\t', ' ').raw, xml(title, text, link, picture, buttons, isSilent).raw) || balloon(title.raw, text.raw) }
    /** Takes back one, or all of them. */
    fun noteAway(tag: String? = null) = ShellNative.ask(Unit) { toastsAway(Shell.ID.raw, (tag ?: "").raw) }

    internal fun xml(title: String, text: String, link: String, picture: File?, buttons: List<Pair<String, String>>, isSilent: Boolean): String = buildString {
        append("<toast launch=\"${safe(link)}\"><visual><binding template=\"ToastGeneric\"><text>${safe(title)}</text>")
        if (text.isNotBlank()) append("<text>${safe(text)}</text>")
        if (picture != null) append("<image placement=\"appLogoOverride\" src=\"${safe(picture.toURI().toString().replaceFirst("file:/", "file:///"))}\"/>")
        append("</binding></visual>")
        if (buttons.isNotEmpty()) append(buttons.take(5).joinToString("", "<actions>", "</actions>") { (name, to) -> "<action content=\"${safe(name)}\" arguments=\"${safe(to)}\"/>" })
        if (isSilent) append("<audio silent=\"true\"/>")
        append("</toast>")
    }
    /** Titles of songs come from the internet: nothing in them may become part of the page, and letters that XML doesn't know would break it. */
    private fun safe(text: String): String = buildString {
        text.codePoints().forEach { c ->
            when {
                c == '&'.code -> append("&amp;"); c == '<'.code -> append("&lt;"); c == '>'.code -> append("&gt;"); c == '"'.code -> append("&quot;"); c == '\''.code -> append("&apos;")
                c == 9 || c == 10 || c == 13 || c in 0x20..0xD7FF || c in 0xE000..0xFFFD || c >= 0x10000 -> appendCodePoint(c)
            }
        }
    }

    init {
        ShellNative.listen { e ->
            when (e.kind) {
                ShellNative.TRAY -> onTray?.invoke()
                ShellNative.TRAY_MENU -> entries.getOrNull(e.a.toInt())?.click?.invoke()
                ShellNative.TOAST -> onNote?.invoke(e.text.substringBefore('\t'), e.text.substringAfter('\t', ""))
            }
        }
    }
}

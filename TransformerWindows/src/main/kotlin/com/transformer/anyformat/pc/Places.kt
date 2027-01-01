package com.transformer.anyformat.pc

import java.io.File

/** Where things are on this computer. */
object Places {
    val home = File(System.getProperty("user.home"))
    val isWindows = System.getProperty("os.name").startsWith("Windows")
    /** The app's own files. Tests give it another place. */
    val own: File by lazy {
        System.getProperty("transformer.home")?.let(::File)
            ?: if (isWindows) File(System.getenv("LOCALAPPDATA") ?: "${home.path}\\AppData\\Local", "Transformer") else File(home, ".local/share/transformer")
    }
    /** Downloads, Pictures and so on. People move them to other drives, and Windows knows where they are. */
    fun of(name: String): File = known.getOrPut(name) {
        val id = mapOf("Downloads" to "{374DE290-123F-4565-9164-39C4925E467B}", "Pictures" to "My Pictures", "Music" to "My Music", "Videos" to "My Video", "Documents" to "Personal", "Desktop" to "Desktop")[name]
        // The program that's asked otherwise takes its time, and writes letters like "ü" in a way that leads to a folder that doesn't exist.
        (if (id != null) ShellFiles.folder(ShellFiles.Folder.valueOf(name)) else null) ?: (if (isWindows && id != null) runCatching {
            val said = ProcessBuilder("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\User Shell Folders", "/v", id).redirectErrorStream(true).start().let { p -> p.inputStream.bufferedReader().readText().also { p.waitFor() } }
            Regex("REG_\\w+\\s+(.+)").find(said)?.groupValues?.get(1)?.trim()?.replace(Regex("%([^%]+)%")) { System.getenv(it.groupValues[1]) ?: it.value }?.let(::File)?.takeIf { it.isAbsolute }
        }.getOrNull() else null) ?: File(home, name)
    }
    /** Windows takes dots and spaces away from the end of a name, and a few old names still belong to machines, with any ending. */
    fun tidy(name: String): String = name.trimEnd(' ', '.').let { if (machines.matches(it)) "_$it" else it }
    private val machines = Regex("(con|prn|aux|nul|conin\\$|conout\\$|com[1-9¹²³]|lpt[1-9¹²³])( *\\..*)?", RegexOption.IGNORE_CASE)
    private val known = java.util.concurrent.ConcurrentHashMap<String, File>()
}

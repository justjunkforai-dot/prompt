@file:Suppress("unused", "UNUSED_PARAMETER")
package android.os

import java.io.File
import javax.swing.SwingUtilities

object Build {
    const val MANUFACTURER = "PC"
    val MODEL: String get() = System.getenv("COMPUTERNAME") ?: "This PC"
    val BRAND = "Windows"
    /** Everything a new phone can draw, Skia can draw here too. */
    object VERSION { const val SDK_INT = 36; val RELEASE: String get() = System.getProperty("os.version") }
}

object SystemClock {
    @JvmStatic fun elapsedRealtime() = System.nanoTime() / 1_000_000
    @JvmStatic fun uptimeMillis() = elapsedRealtime()
    @JvmStatic fun elapsedRealtimeNanos() = System.nanoTime()
}

class Looper private constructor() {
    val thread: Thread get() = main
    companion object {
        private val one = Looper()
        internal val main: Thread by lazy { var t: Thread? = null; if (SwingUtilities.isEventDispatchThread()) t = Thread.currentThread() else SwingUtilities.invokeAndWait { t = Thread.currentThread() }; t!! }
        @JvmStatic fun getMainLooper() = one
        @JvmStatic fun myLooper(): Looper? = if (SwingUtilities.isEventDispatchThread()) one else null
    }
}
/** Everything it's given happens on the main thread. */
class Handler(looper: Looper) {
    private val waiting = java.util.concurrent.ConcurrentHashMap<Runnable, javax.swing.Timer>()
    fun post(what: Runnable): Boolean { SwingUtilities.invokeLater(what); return true }
    fun postDelayed(what: Runnable, time: Long): Boolean { waiting[what] = javax.swing.Timer(time.toInt()) { waiting.remove(what); what.run() }.apply { isRepeats = false; start() }; return true }
    fun removeCallbacks(what: Runnable) { waiting.remove(what)?.stop() }
}

object Environment {
    const val DIRECTORY_DOWNLOADS = "Downloads"
    const val DIRECTORY_PICTURES = "Pictures"
    const val DIRECTORY_MUSIC = "Music"
    const val DIRECTORY_MOVIES = "Videos"
    @JvmStatic fun getExternalStorageDirectory() = File(System.getProperty("user.home"))
    @JvmStatic fun getExternalStoragePublicDirectory(name: String): File = com.transformer.anyformat.pc.Places.of(name)
}

class Bundle { private val all = HashMap<String, Any?>(); fun getString(key: String) = all[key] as? String; fun putString(key: String, value: String?) { all[key] = value }; fun putLong(key: String, value: Long) { all[key] = value } }

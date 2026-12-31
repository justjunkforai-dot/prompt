@file:Suppress("unused")
package android.util

object Log {
    private fun say(level: String, tag: String, text: String, error: Throwable?): Int { System.err.println("$level/$tag: $text"); error?.printStackTrace(); return 0 }
    @JvmStatic fun d(tag: String, text: String) = say("D", tag, text, null)
    @JvmStatic fun i(tag: String, text: String) = say("I", tag, text, null)
    @JvmStatic fun w(tag: String, text: String, error: Throwable? = null) = say("W", tag, text, error)
    @JvmStatic fun w(tag: String, error: Throwable?) = say("W", tag, "", error)
    @JvmStatic fun e(tag: String, text: String, error: Throwable? = null) = say("E", tag, text, error)
    @JvmStatic fun isLoggable(tag: String, level: Int) = false
    const val DEBUG = 3
}

/** Forgets what nobody asked for the longest. */
open class LruCache<K : Any, V : Any>(private val most: Int) {
    private val all = LinkedHashMap<K, V>(16, 0.75f, true)
    private var size = 0
    protected open fun sizeOf(key: K, value: V) = 1
    @Synchronized operator fun get(key: K): V? = all[key]
    @Synchronized fun put(key: K, value: V): V? {
        size += sizeOf(key, value)
        val old = all.put(key, value)?.also { size -= sizeOf(key, it) }
        val walk = all.entries.iterator()
        while (size > most && walk.hasNext()) { val (k, v) = walk.next(); walk.remove(); size -= sizeOf(k, v) }
        return old
    }
    @Synchronized fun remove(key: K): V? = all.remove(key)?.also { size -= sizeOf(key, it) }
    @Synchronized fun evictAll() { all.clear(); size = 0 }
    @Synchronized fun snapshot(): Map<K, V> = LinkedHashMap(all)
    @Synchronized fun size() = size
}

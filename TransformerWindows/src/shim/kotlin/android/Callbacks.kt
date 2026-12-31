@file:Suppress("unused")
package android.content
interface ComponentCallbacks2 {
    fun onTrimMemory(level: Int)
    fun onConfigurationChanged(new: android.content.res.Configuration)
    fun onLowMemory()
    companion object { const val TRIM_MEMORY_BACKGROUND = 40 }
}

@file:Suppress("unused")
package android.content.res

class Configuration(val screenWidthDp: Int = 0, val screenHeightDp: Int = 0, val fontScale: Float = 1f, val orientation: Int = 2, val keyboard: Int = KEYBOARD_QWERTY) {
    companion object { const val KEYBOARD_QWERTY = 2; const val ORIENTATION_LANDSCAPE = 2; const val ORIENTATION_PORTRAIT = 1 }
}
class DisplayMetrics(@JvmField val density: Float = 1f)
class Resources { val displayMetrics = DisplayMetrics(); val configuration = Configuration() }
